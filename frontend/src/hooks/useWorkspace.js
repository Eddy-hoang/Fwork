import { useState, useEffect, useCallback } from "react";
import toast from "react-hot-toast";
import api, { columnApi, workspaceApi } from "../lib/api";
import { useBoards } from "../context/BoardsContext";

/**
 * Aggregates every board the user can see into a single flat list of tasks
 * (each tagged with its board + status) and a de-duplicated member directory.
 */
export const useWorkspace = () => {
  const {
    boards,
    workspaces,
    currentWorkspace,
    setCurrentWorkspace,
    refreshWorkspaces,
    deleteWorkspace,
    loading: boardsLoading,
  } = useBoards();

  const [taskSnapshot, setTaskSnapshot] = useState(null);
  const [memberSnapshot, setMemberSnapshot] = useState(null);
  const [loading, setLoading] = useState(true);

  const workspaceId = currentWorkspace?.id;
  const fetchMembers = useCallback(async () => {
    if (!workspaceId) return;
    try {
      const res = await workspaceApi.getMembers(workspaceId);
      if (Array.isArray(res)) setMemberSnapshot({ workspaceId, members: res });
    } catch (e) {
      console.error("Failed to fetch workspace members", e);
    }
  }, [workspaceId]);

  useEffect(() => {
    if (boardsLoading) return;
    if (!boards || !boards.length) {
      setTaskSnapshot({ workspaceId, tasks: [] });
      setLoading(false);
      return;
    }

    let cancelled = false;
    setLoading(true);

    Promise.all(
      boards.filter((board) => board.workspaceId === workspaceId).map(async (b) => {
        const [colsRes, tasksRes] = await Promise.all([
          columnApi.list(b.id),
          api.get(`/boards/${b.id}/tasks`),
        ]);

        const board = b;
        const rawCols = Array.isArray(colsRes) ? colsRes : (colsRes?.data || []);
        const rawTasks = Array.isArray(tasksRes) ? tasksRes : (tasksRes?.data || []);

        const colTitleMap = {};
        rawCols.forEach((c) => {
          const cId = c.id;
          const cTitle = c.title || c.name || "Untitled";
          if (cId) colTitleMap[cId] = cTitle;
        });

        const boardTasks = rawTasks.map((t) => {
          const colId = t.column_id || t.columnId;
          const assigneeId = t.assignee_id || t.assigneeId || (typeof t.assignee === "object" ? t.assignee?.id : t.assignee);
          const dueDate = t.due_date || t.dueDate;
          return {
            ...t,
            board_id: board.id,
            board_title: board.title,
            board_color: board.color,
            column_id: colId,
            columnId: colId,
            assignee_id: assigneeId,
            assigneeId: assigneeId,
            due_date: dueDate,
            dueDate: dueDate,
            status: colTitleMap[colId] || "",
          };
        });

        return boardTasks;
      })
    ).then((results) => {
      if (cancelled) return;
      const allTasks = results.flat().filter(Boolean);
      setTaskSnapshot({ workspaceId, tasks: allTasks });
    }).catch(() => {
      if (!cancelled) toast.error("Could not load workspace tasks");
    }).finally(() => {
      if (!cancelled) setLoading(false);
    });

    return () => {
      cancelled = true;
    };
  }, [boards, boardsLoading, workspaceId]);

  // Fetch workspace members when currentWorkspace changes
  useEffect(() => {
    fetchMembers();
  }, [fetchMembers]);

  return {
    tasks: workspaceId && taskSnapshot?.workspaceId === workspaceId ? taskSnapshot.tasks : [],
    members: workspaceId && memberSnapshot?.workspaceId === workspaceId ? memberSnapshot.members : [],
    boards,
    workspaces,
    currentWorkspace,
    setCurrentWorkspace,
    refreshWorkspaces,
    deleteWorkspace,
    refreshMembers: fetchMembers,
    loading: loading || boardsLoading,
  };
};
