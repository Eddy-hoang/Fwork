package com.intern.fwork.services;

import com.intern.fwork.entities.*;
import com.intern.fwork.enums.Role;
import com.intern.fwork.enums.WorkspaceRole;
import com.intern.fwork.exceptions.BoardColumnNotFoundException;
import com.intern.fwork.exceptions.DuplicateResourceException;
import com.intern.fwork.exceptions.TaskNotFoundException;
import com.intern.fwork.repositories.*;
import com.intern.fwork.security.CustomUserDetails;
import org.junit.jupiter.api.Test;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.context.jdbc.Sql;
import org.springframework.transaction.annotation.Transactional;

import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@SpringBootTest
@ActiveProfiles("test")
@Transactional
class AiWorkspaceIsolationIntegrationTest {
    @Autowired private AIService ai;
    @Autowired private UserRepository users;
    @Autowired private WorkspaceRepository workspaces;
    @Autowired private WorkspaceMemberRepository memberships;
    @Autowired private BoardRepository boards;
    @Autowired private BoardColumnRepository columns;
    @Autowired private TaskRepository tasks;
    @MockitoBean private ChatModel chatModel;

    @Test
    void resourceReferencesAreCheckedBeforeCallingTheModelOrSavingTasks() {
        User owner = newUser();
        User otherOwner = newUser();
        Workspace workspace = newWorkspace(owner);
        Workspace foreignWorkspace = newWorkspace(otherOwner);
        Board board = newBoard(workspace, owner);
        BoardColumn siblingColumn = newColumn(newBoard(workspace, owner));
        Board foreignBoard = newBoard(foreignWorkspace, otherOwner);
        BoardColumn foreignColumn = newColumn(foreignBoard);
        Task siblingTask = tasks.save(Task.builder().title("Scoped fixture").column(siblingColumn)
                .createdBy(owner).updatedBy(owner).position(0).build());
        Task foreignTask = tasks.save(Task.builder().title("Scoped fixture").column(foreignColumn)
                .createdBy(otherOwner).updatedBy(otherOwner).position(0).build());
        CustomUserDetails principal = new CustomUserDetails(owner);
        SecurityContextHolder.getContext().setAuthentication(
                UsernamePasswordAuthenticationToken.authenticated(principal, null, principal.getAuthorities()));
        try {
            assertThrows(AccessDeniedException.class,
                    () -> ai.generateTasks(foreignBoard.getId(), "test", 1, foreignColumn.getId(), null));
            for (UUID columnId : new UUID[]{siblingColumn.getId(), foreignColumn.getId(), UUID.randomUUID()}) {
                assertThrows(BoardColumnNotFoundException.class,
                        () -> ai.generateTasks(board.getId(), "test", 1, columnId, null));
            }
            for (UUID taskId : new UUID[]{siblingTask.getId(), foreignTask.getId(), UUID.randomUUID()}) {
                assertThrows(TaskNotFoundException.class, () -> ai.breakdownTask(board.getId(), taskId));
            }
            verifyNoInteractions(chatModel);
            assertEquals(1, tasks.findByColumnIdAndIsArchivedFalseOrderByPositionAsc(foreignColumn.getId()).size());
        } finally {
            SecurityContextHolder.clearContext();
        }
    }

    @Test
    void authorizedGenerationHandlesModelOutputAndUnavailableProvider() {
        User owner = newUser();
        Board board = newBoard(newWorkspace(owner), owner);
        BoardColumn column = newColumn(board);
        CustomUserDetails principal = new CustomUserDetails(owner);
        SecurityContextHolder.getContext().setAuthentication(
                UsernamePasswordAuthenticationToken.authenticated(principal, null, principal.getAuthorities()));
        when(chatModel.call(anyString()))
                .thenReturn("[{\"title\":\"Mock model task\",\"description\":\"Test output\",\"priority\":\"high\"}]")
                .thenThrow(new IllegalStateException("Provider unavailable"));

        try {
            ai.generateTasks(board.getId(), "Release", 1, column.getId(), null);
            ai.generateTasks(board.getId(), "Release", 1, column.getId(), null);
            var saved = tasks.findByColumnIdAndIsArchivedFalseOrderByPositionAsc(column.getId());
            assertEquals(2, saved.size());
            assertEquals("Mock model task", saved.getFirst().getTitle());
            assertTrue(saved.getLast().getTitle().contains("Release"));
        } finally {
            SecurityContextHolder.clearContext();
        }
    }

    @Test
    @Sql("/db/migration/V3__ai_task_batches.sql")
    @Sql(statements = "DROP TABLE ai_task_batches", executionPhase = Sql.ExecutionPhase.AFTER_TEST_METHOD)
    void retryReturnsExistingBatchAndRejectsDifferentInput() {
        User owner = newUser();
        Board board = newBoard(newWorkspace(owner), owner);
        BoardColumn column = newColumn(board);
        var principal = new CustomUserDetails(owner);
        SecurityContextHolder.getContext().setAuthentication(
                UsernamePasswordAuthenticationToken.authenticated(principal, null, principal.getAuthorities()));
        UUID key = UUID.randomUUID();
        when(chatModel.call(anyString())).thenReturn("[{\"title\":\"One task\",\"priority\":\"high\"}]");
        try {
            var first = ai.generateTasks(board.getId(), "Release", 1, column.getId(), key);
            var replay = ai.generateTasks(board.getId(), "Release", 1, column.getId(), key);
            assertEquals(first.toString(), replay.toString());
            assertEquals(1, tasks.findByColumnIdAndIsArchivedFalseOrderByPositionAsc(column.getId()).size());
            assertThrows(DuplicateResourceException.class,
                    () -> ai.generateTasks(board.getId(), "Other goal", 1, column.getId(), key));
        } finally {
            SecurityContextHolder.clearContext();
        }
    }

    private User newUser() {
        return users.save(User.builder().name("AI scope fixture").email(UUID.randomUUID() + "@example.invalid")
                .passwordHash("test fixture").role(Role.USER).build());
    }

    private Workspace newWorkspace(User owner) {
        Workspace workspace = workspaces.save(Workspace.builder().name("AI scope").slug(UUID.randomUUID().toString())
                .createdBy(owner).updatedBy(owner).build());
        memberships.save(WorkspaceMember.builder().workspace(workspace).user(owner).role(WorkspaceRole.OWNER).build());
        return workspace;
    }

    private Board newBoard(Workspace workspace, User owner) {
        return boards.save(Board.builder().title("AI scope").workspace(workspace).createdBy(owner).updatedBy(owner).build());
    }

    private BoardColumn newColumn(Board board) {
        return columns.save(BoardColumn.builder().name("AI scope").position(0).board(board).build());
    }
}
