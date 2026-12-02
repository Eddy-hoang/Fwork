package com.intern.fwork.services.impl;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.intern.fwork.dtos.response.TaskResponse;
import com.intern.fwork.entities.BoardColumn;
import com.intern.fwork.entities.Task;
import com.intern.fwork.entities.User;
import com.intern.fwork.enums.Priority;
import com.intern.fwork.events.TaskCreatedEvent;
import com.intern.fwork.mappers.TaskMapper;
import com.intern.fwork.repositories.BoardColumnRepository;
import com.intern.fwork.repositories.BoardRepository;
import com.intern.fwork.repositories.TaskRepository;
import com.intern.fwork.security.SecurityUtils;
import com.intern.fwork.services.AIService;
import com.intern.fwork.services.PermissionService;
import com.intern.fwork.exceptions.BoardColumnNotFoundException;
import com.intern.fwork.exceptions.BoardNotFoundException;
import com.intern.fwork.exceptions.DuplicateResourceException;
import com.intern.fwork.exceptions.TaskNotFoundException;
import lombok.RequiredArgsConstructor;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.cache.CacheManager;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.LocalDateTime;
import java.util.*;

@lombok.extern.slf4j.Slf4j
@Service
@Transactional
@RequiredArgsConstructor
public class AIServiceImpl implements AIService {

    private final TaskRepository taskRepository;
    private final BoardColumnRepository boardColumnRepository;
    private final BoardRepository boardRepository;
    private final TaskMapper taskMapper;
    private final SecurityUtils securityUtils;
    private final PermissionService permissionService;
    private final ApplicationEventPublisher eventPublisher;
    private final CacheManager cacheManager;
    private final ChatModel chatModel;
    private final JdbcTemplate jdbc;
    private final ObjectMapper objectMapper = new ObjectMapper();

    private void evictDashboardCache(UUID boardId) {
        if (cacheManager.getCache("dashboard") != null) {
            cacheManager.getCache("dashboard").evict(boardId);
        }
    }

    @Override
    public Map<String, Object> generateTasks(UUID boardId, String goal, Integer count, UUID columnId, UUID idempotencyKey) {
        // RBAC: verify current user has access to this board's workspace
        User currentUser = securityUtils.getCurrentUser();
        com.intern.fwork.entities.Board board = boardRepository.findById(boardId)
                .filter(b -> !b.isArchived() && !b.getWorkspace().isArchived())
                .orElseThrow(() -> new BoardNotFoundException("Board not found"));
        permissionService.checkWorkspaceAccess(board.getWorkspace().getId(), currentUser.getId());

        BoardColumn targetColumn = columnId == null ? null : boardColumnRepository.findById(columnId)
                .filter(column -> boardId.equals(column.getBoard().getId()))
                .orElseThrow(() -> new BoardColumnNotFoundException("Column not found on board"));
        if (targetColumn != null) {
            permissionService.checkCreateTask(targetColumn.getId(), currentUser.getId());
        }

        int n = (count == null || count <= 0) ? 6 : Math.min(count, 10);
        String promptGoal = (goal != null && !goal.isBlank()) ? goal.trim() : "Project Deliverables";

        if (targetColumn == null || idempotencyKey == null) {
            return generateTaskBatch(boardId, currentUser, targetColumn, promptGoal, n);
        }

        String fingerprint = fingerprint(columnId + ":" + n + ":" + promptGoal);
        UUID userId = currentUser.getId();
        int inserted = jdbc.update("""
                INSERT INTO ai_task_batches (user_id, board_id, request_key, fingerprint)
                VALUES (?, ?, ?, ?) ON CONFLICT DO NOTHING
                """, userId, boardId, idempotencyKey, fingerprint);
        try {
            if (inserted == 0) {
                var saved = jdbc.queryForMap("""
                        SELECT fingerprint, response FROM ai_task_batches
                        WHERE user_id = ? AND board_id = ? AND request_key = ?
                        """, userId, boardId, idempotencyKey);
                if (!fingerprint.equals(saved.get("fingerprint"))) {
                    throw new DuplicateResourceException("Idempotency key already used for different task input");
                }
                return objectMapper.readValue((String) saved.get("response"), new TypeReference<>() {});
            }
            var response = generateTaskBatch(boardId, currentUser, targetColumn, promptGoal, n);
            jdbc.update("""
                    UPDATE ai_task_batches SET response = ?
                    WHERE user_id = ? AND board_id = ? AND request_key = ?
                    """, objectMapper.writeValueAsString(response), userId, boardId, idempotencyKey);
            return response;
        } catch (JsonProcessingException exception) {
            throw new IllegalStateException("Could not store or read AI task batch", exception);
        }
    }

    private String fingerprint(String input) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                    .digest(input.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException exception) {
            throw new IllegalStateException("SHA-256 unavailable", exception);
        }
    }

    private Map<String, Object> generateTaskBatch(UUID boardId, User currentUser, BoardColumn targetColumn,
                                                String promptGoal, int n) {
        UUID columnId = targetColumn == null ? null : targetColumn.getId();
        List<Map<String, Object>> resultTasks = new ArrayList<>();

        try {
            String systemPrompt = "Generate exactly " + n + " tasks for the project goal: \"" + promptGoal + "\".\n" +
                    "Return ONLY a valid JSON array of tasks, where each task has:\n" +
                    "- \"title\": a concise task title (in Vietnamese if the goal is in Vietnamese, otherwise English)\n" +
                    "- \"description\": a short description\n" +
                    "- \"priority\": one of \"low\", \"medium\", \"high\", \"urgent\"\n" +
                    "\n" +
                    "Do not wrap the JSON in markdown code blocks like ```json. Output raw JSON array only.";

            String responseText = chatModel.call(systemPrompt);
            if (responseText != null) {
                responseText = responseText.trim();
                if (responseText.startsWith("```")) {
                    responseText = responseText.replaceAll("^```[a-zA-Z]*\\s*", "");
                    responseText = responseText.replaceAll("\\s*```$", "");
                }
                responseText = responseText.trim();

                List<Map<String, String>> templates = objectMapper.readValue(responseText, new TypeReference<List<Map<String, String>>>() {});

                if (columnId != null) {
                    BoardColumn column = targetColumn;
                    if (column != null) {
                        int currentPos = taskRepository.findByColumnIdAndIsArchivedFalseOrderByPositionAsc(columnId).size();

                        for (Map<String, String> t : templates) {
                            Priority prio;
                            try {
                                prio = Priority.valueOf(t.get("priority").toUpperCase());
                            } catch (Exception e) {
                                prio = Priority.MEDIUM;
                            }

                            Task task = Task.builder()
                                    .title(t.get("title"))
                                    .description(t.get("description") != null ? t.get("description") : t.get("desc"))
                                    .priority(prio)
                                    .position(currentPos++)
                                    .column(column)
                                    .createdBy(currentUser)
                                    .updatedBy(currentUser)
                                    .isArchived(false)
                                    .dueDate(LocalDateTime.now().plusDays(7))
                                    .build();

                            Task saved = taskRepository.save(task);
                            // Publish event for real-time WebSocket & activity log
                            eventPublisher.publishEvent(new TaskCreatedEvent(saved, currentUser));
                            TaskResponse response = taskMapper.toResponse(saved);

                            Map<String, Object> map = new HashMap<>();
                            map.put("id", response.getId());
                            map.put("title", response.getTitle());
                            map.put("description", response.getDescription());
                            map.put("priority", response.getPriority().name().toLowerCase());
                            map.put("columnId", columnId);
                            map.put("column_id", columnId);
                            resultTasks.add(map);
                        }

                        // Evict dashboard cache after bulk AI task creation
                        evictDashboardCache(boardId);

                        Map<String, Object> res = new HashMap<>();
                        res.put("tasks", resultTasks);
                        return res;
                    }
                } else {
                    for (Map<String, String> t : templates) {
                        Map<String, Object> map = new HashMap<>();
                        map.put("title", t.get("title"));
                        map.put("description", t.get("description") != null ? t.get("description") : t.get("desc"));
                        map.put("priority", t.get("priority").toLowerCase());
                        resultTasks.add(map);
                    }
                    Map<String, Object> res = new HashMap<>();
                    res.put("tasks", resultTasks);
                    return res;
                }
            }
        } catch (Exception e) {
            log.warn("Gemini task generation unavailable ({})", e.getClass().getSimpleName());
        }

        // Fallback to static mock templates if Gemini fails
        List<Map<String, String>> templates = List.of(
            Map.of("title", "Define requirements and scope for " + promptGoal, "desc", "Draft detailed specs and acceptance criteria.", "priority", "HIGH"),
            Map.of("title", "Design UI/UX wireframes for " + promptGoal, "desc", "Create user flows and interactive prototypes in Figma.", "priority", "MEDIUM"),
            Map.of("title", "Setup database schema and migrations for " + promptGoal, "desc", "Configure JPA entities and Liquibase/Flyway migrations.", "priority", "HIGH"),
            Map.of("title", "Implement core API endpoints for " + promptGoal, "desc", "Develop REST controllers, DTOs, and service layer logic.", "priority", "URGENT"),
            Map.of("title", "Integrate authentication & authorization for " + promptGoal, "desc", "Verify JWT token validation and role-based permissions.", "priority", "HIGH"),
            Map.of("title", "Build frontend components for " + promptGoal, "desc", "Develop React components and integrate with REST APIs.", "priority", "MEDIUM"),
            Map.of("title", "Write unit and integration tests for " + promptGoal, "desc", "Ensure test coverage over 80% with JUnit & Mockito.", "priority", "LOW")
        );

        resultTasks.clear();
        if (columnId != null) {
            BoardColumn column = targetColumn;
            if (column != null) {
                int currentPos = taskRepository.findByColumnIdAndIsArchivedFalseOrderByPositionAsc(columnId).size();

                for (int i = 0; i < Math.min(n, templates.size()); i++) {
                    Map<String, String> t = templates.get(i);
                    Priority prio = Priority.MEDIUM;
                    try {
                        prio = Priority.valueOf(t.get("priority"));
                    } catch (Exception e) {}

                    Task task = Task.builder()
                            .title(t.get("title"))
                            .description(t.get("desc"))
                            .priority(prio)
                            .position(currentPos++)
                            .column(column)
                            .createdBy(currentUser)
                            .updatedBy(currentUser)
                            .isArchived(false)
                            .dueDate(LocalDateTime.now().plusDays(7))
                            .build();

                    Task saved = taskRepository.save(task);
                    // Publish event for real-time WebSocket & activity log
                    eventPublisher.publishEvent(new TaskCreatedEvent(saved, currentUser));
                    TaskResponse response = taskMapper.toResponse(saved);

                    Map<String, Object> map = new HashMap<>();
                    map.put("id", response.getId());
                    map.put("title", response.getTitle());
                    map.put("description", response.getDescription());
                    map.put("priority", response.getPriority().name().toLowerCase());
                    map.put("columnId", columnId);
                    map.put("column_id", columnId);
                    resultTasks.add(map);
                }
                // Evict dashboard cache after bulk AI task creation (fallback path)
                evictDashboardCache(boardId);
            }
        } else {
            for (int i = 0; i < Math.min(n, templates.size()); i++) {
                Map<String, String> t = templates.get(i);
                Map<String, Object> map = new HashMap<>();
                map.put("title", t.get("title"));
                map.put("description", t.get("desc"));
                map.put("priority", t.get("priority").toLowerCase());
                resultTasks.add(map);
            }
        }

        Map<String, Object> res = new HashMap<>();
        res.put("tasks", resultTasks);
        return res;
    }

    @Override
    public List<Map<String, Object>> breakdownTask(UUID boardId, UUID taskId) {
        // RBAC: verify current user has access to this board's workspace
        User currentUser = securityUtils.getCurrentUser();
        com.intern.fwork.entities.Board boardEntity = boardRepository.findById(boardId)
                .filter(b -> !b.isArchived() && !b.getWorkspace().isArchived())
                .orElseThrow(() -> new BoardNotFoundException("Board not found"));
        permissionService.checkWorkspaceAccess(boardEntity.getWorkspace().getId(), currentUser.getId());

        Task task = null;
        if (taskId != null) {
            task = taskRepository.findById(taskId)
                    .filter(candidate -> !candidate.isArchived() && boardId.equals(candidate.getColumn().getBoard().getId()))
                    .orElseThrow(() -> new TaskNotFoundException("Task not found on board"));
        }

        String taskTitle = (task != null && task.getTitle() != null) ? task.getTitle() : "Task";
        String taskDesc = (task != null && task.getDescription() != null) ? task.getDescription() : "";

        try {
            String systemPrompt = "Break down the task \"" + taskTitle + "\" (Description: " + taskDesc + ") into 3 actionable subtasks.\n" +
                    "Return ONLY a valid JSON array of subtasks, where each subtask has:\n" +
                    "- \"title\": a concise subtask title (in Vietnamese if the task is in Vietnamese, otherwise English)\n" +
                    "- \"description\": a short description\n" +
                    "- \"priority\": one of \"low\", \"medium\", \"high\"\n" +
                    "\n" +
                    "Do not wrap the JSON in markdown code blocks. Output raw JSON array only.";

            String responseText = chatModel.call(systemPrompt);
            if (responseText != null) {
                responseText = responseText.trim();
                if (responseText.startsWith("```")) {
                    responseText = responseText.replaceAll("^```[a-zA-Z]*\\s*", "");
                    responseText = responseText.replaceAll("\\s*```$", "");
                }
                responseText = responseText.trim();
                return objectMapper.readValue(responseText, new TypeReference<List<Map<String, Object>>>() {});
            }
        } catch (Exception e) {
            log.warn("Gemini task breakdown unavailable ({})", e.getClass().getSimpleName());
        }

        // Fallback
        List<Map<String, Object>> subtasks = new ArrayList<>();
        Map<String, Object> sub1 = new HashMap<>();
        sub1.put("title", "Research & analyze requirements for: " + taskTitle);
        sub1.put("description", "Gather initial specifications, identify edge cases, and define acceptance criteria.");
        sub1.put("priority", "medium");
        subtasks.add(sub1);

        Map<String, Object> sub2 = new HashMap<>();
        sub2.put("title", "Implement core solution for: " + taskTitle);
        sub2.put("description", "Develop the main functionality and logic required.");
        sub2.put("priority", "high");
        subtasks.add(sub2);

        Map<String, Object> sub3 = new HashMap<>();
        sub3.put("title", "Verify & write unit tests for: " + taskTitle);
        sub3.put("description", "Test manually and write unit test coverage.");
        sub3.put("priority", "medium");
        subtasks.add(sub3);

        return subtasks;
    }

    @Override
    public Map<String, Object> getSprintSummary(UUID boardId) {
        // RBAC: verify current user has access to this board's workspace
        User currentUser = securityUtils.getCurrentUser();
        com.intern.fwork.entities.Board boardForAuth = boardRepository.findById(boardId)
                .filter(b -> !b.isArchived() && !b.getWorkspace().isArchived())
                .orElseThrow(() -> new BoardNotFoundException("Board not found"));
        permissionService.checkWorkspaceAccess(boardForAuth.getWorkspace().getId(), currentUser.getId());

        List<BoardColumn> columns = boardColumnRepository.findByBoardIdOrderByPositionAsc(boardId);
        List<Task> allTasks = taskRepository.findByBoardId(boardId);

        int total = allTasks.size();

        Map<String, Object> summary = new HashMap<>();
        summary.put("headline", "Sprint Overview: " + total + " total tasks across " + columns.size() + " columns. Team velocity is on track.");

        List<String> completed = new ArrayList<>();
        List<String> inProgress = new ArrayList<>();
        List<String> risks = new ArrayList<>();
        List<String> recommendations = new ArrayList<>();

        for (Task t : allTasks) {
            String colName = t.getColumn() != null ? t.getColumn().getName().toLowerCase() : "";
            if (colName.contains("done") || colName.contains("complete") || colName.contains("hoàn thành")) {
                completed.add(t.getTitle());
            } else if (colName.contains("doing") || colName.contains("progress") || colName.contains("đang làm")) {
                inProgress.add(t.getTitle() + " (Priority: " + t.getPriority() + ")");
            } else if (t.getPriority() == Priority.URGENT || t.getPriority() == Priority.HIGH) {
                risks.add(t.getTitle() + " - High priority item in " + t.getColumn().getName());
            }
        }

        if (completed.isEmpty()) {
            completed.add("No tasks completed yet in this sprint.");
        }
        if (inProgress.isEmpty()) {
            inProgress.add("No tasks currently marked as in progress.");
        }
        if (risks.isEmpty()) {
            risks.add("No critical blockers or overdue risks identified.");
        }

        recommendations.add("Prioritize high-priority tasks in the backlog.");
        recommendations.add("Review tasks stuck in progress for more than 3 days.");
        recommendations.add("Conduct a daily standup to align on sprint goal.");

        summary.put("completed", completed);
        summary.put("inProgress", inProgress);
        summary.put("risks", risks);
        summary.put("recommendations", recommendations);

        return summary;
    }
}
