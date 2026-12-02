import axios from "axios";
import { disconnectSocket } from "./socket";

const TOKEN_KEY = "kanban_token";
const REFRESH_TOKEN_KEY = "kanban_refresh_token";
const SESSION_KEY = "kanban_session_id";
const REFRESH_PENDING_KEY = "kanban_refresh_pending";
const getSessionId = () => localStorage.getItem(SESSION_KEY);
export const getToken = () => localStorage.getItem(TOKEN_KEY);
export const getRefreshToken = () => localStorage.getItem(REFRESH_TOKEN_KEY);
const setToken = (t, rt) => {
  if (t) localStorage.setItem(TOKEN_KEY, t);
  if (rt) localStorage.setItem(REFRESH_TOKEN_KEY, rt);
};
const startSession = (token, refreshToken) => {
  clearToken();
  localStorage.setItem(SESSION_KEY, crypto.getRandomValues(new Uint32Array(4)).join("-"));
  setToken(token, refreshToken);
};
export const clearToken = () => {
  localStorage.removeItem(REFRESH_PENDING_KEY);
  localStorage.removeItem(SESSION_KEY);
  localStorage.removeItem(TOKEN_KEY);
  localStorage.removeItem(REFRESH_TOKEN_KEY);
};

const api = axios.create({
  baseURL: import.meta.env.VITE_API_URL || "/api",
  timeout: 15000,
});

/** @typedef {import("axios").InternalAxiosRequestConfig & {_retry?: boolean, _sessionId?: string | null}} SessionRequest */
api.interceptors.request.use(/** @param {SessionRequest} config */ (config) => {
  if (config._retry && config._sessionId !== getSessionId()) throw new Error("Session changed");
  config._sessionId = getSessionId();
  const token = getToken();
  if (token) {
    config.headers.Authorization = `Bearer ${token}`;
  }
  return config;
});

const requestError = (error) => Object.assign(new Error(
  error.response?.data?.message || error.response?.data?.error || error.message || "Request failed"
), { status: error.response?.status });

const endSession = () => {
  clearToken();
  disconnectSocket();
  if (!window.location.pathname.startsWith("/login")) window.location.assign("/login");
};

async function refreshSession(request) {
  if (!navigator.locks) {
    endSession();
    throw new Error("Sign in again to continue");
  }
  return navigator.locks.request("fwork-refresh-session", async () => {
    if (request._sessionId !== getSessionId()) throw new Error("Session changed");
    const token = getToken();
    const refreshToken = getRefreshToken();
    if (!token || !refreshToken) throw new Error("Session ended");
    if (request.headers.Authorization !== `Bearer ${token}`) return token;
    if (localStorage.getItem(REFRESH_PENDING_KEY)) {
      endSession();
      throw new Error("Sign in again to continue");
    }

    // A refresh with no response may already have consumed this token.
    localStorage.setItem(REFRESH_PENDING_KEY, "1");
    try {
      const response = await axios.post(`${api.defaults.baseURL}/auth/refresh`, { refreshToken },
        { timeout: api.defaults.timeout });
      const { accessToken, refreshToken: rotated } = response.data?.data || response.data;
      if (request._sessionId !== getSessionId() || getRefreshToken() !== refreshToken) {
        throw new Error("Session changed");
      }
      if (!accessToken || !rotated) throw new Error("Invalid refresh response");
      setToken(accessToken, rotated);
      localStorage.removeItem(REFRESH_PENDING_KEY);
      return accessToken;
    } catch (error) {
      if (request._sessionId === getSessionId() && getRefreshToken() === refreshToken
          && [401, 403, 404].includes(error.response?.status)) {
        endSession();
      }
      throw requestError(error);
    }
  });
}


// Unwrap backend ApiResponse<T> format: { success, status, message, data }
api.interceptors.response.use(
  (res) => {
    // If backend returns standard ApiResponse wrapper, extract data field if success is true
    if (res.data && typeof res.data === "object" && "success" in res.data) {
      if (res.data.success === false) {
        return Promise.reject(new Error(res.data.message || "Request failed"));
      }
      return res.data.data !== undefined ? res.data.data : res.data;
    }
    return res.data;
  },
  async (error) => {
    const originalRequest = error.config;
    const isAuthUrl =
      originalRequest?.url?.includes("/auth/login") ||
      originalRequest?.url?.includes("/auth/register") ||
      originalRequest?.url?.includes("/auth/refresh");

    if (error.response?.status === 401 && !isAuthUrl && originalRequest?._sessionId === getSessionId()) {
      if (originalRequest && !originalRequest._retry && getRefreshToken()) {
        originalRequest._retry = true;
        const token = await refreshSession(originalRequest);
        originalRequest.headers.Authorization = `Bearer ${token}`;
        return api(originalRequest);
      }
      endSession();
    }
    throw requestError(error);
  }
);

export default api;

export const authApi = {
  register: (data) =>
    api.post("/auth/register", data).then((res) => {
      const token = res?.accessToken || res?.token;
      if (token) startSession(token, res?.refreshToken);
      return { token, refreshToken: res?.refreshToken, user: res?.user || res };
    }),
  login: (data) =>
    api.post("/auth/login", data).then((res) => {
      const token = res?.accessToken || res?.token;
      if (token) startSession(token, res?.refreshToken);
      return { token, refreshToken: res?.refreshToken, user: res?.user || res };
    }),
  google: (idToken) =>
    api.post("/auth/google", { token: idToken }).then((res) => {
      const token = res?.accessToken || res?.token;
      if (token) startSession(token, res?.refreshToken);
      return { token, refreshToken: res?.refreshToken, user: res?.user || res };
    }),
  me: () => api.get("/auth/me"),
  logout: () => {
    const rt = getRefreshToken();
    if (rt) {
      return api.post("/auth/logout", { refreshToken: rt }).catch(() => {});
    }
    return Promise.resolve();
  },
};

export const userApi = {
  search: (query) => api.get(`/users/search?q=${encodeURIComponent(query)}`),
  updateProfile: (data) => api.put("/users/me", data),
};

export const workspaceApi = {
  list: () => api.get("/workspaces"),
  get: (id) => api.get(`/workspaces/${id}`),
  create: (data) => api.post("/workspaces", data),
  update: (id, data) => api.patch(`/workspaces/${id}`, data),
  remove: (id) => api.delete(`/workspaces/${id}`),
  getMembers: (id) => api.get(`/workspaces/${id}/members`),
  addMember: (id, data) => api.post(`/workspaces/${id}/members`, data),
  removeMember: (workspaceId, userId) => api.delete(`/workspaces/${workspaceId}/members/${userId}`),
  sendInvitation: (id, data) => api.post(`/workspaces/${id}/invitations`, data),
  acceptInvitation: (token) => api.post("/invitations/accept", null, { params: { token } }),
  updateMemberRole: (id, data) => api.patch(`/workspaces/${id}/members/role`, data),
  transferOwnership: (id, data) => api.post(`/workspaces/${id}/transfer-ownership`, data),
};

export const boardApi = {
  list: (workspaceId) =>
    workspaceId && workspaceId !== "undefined"
      ? api.get(`/workspaces/${workspaceId}/boards`)
      : api.get("/boards"),
  create: (workspaceIdOrData, data) => {
    if (workspaceIdOrData && typeof workspaceIdOrData === "string" && workspaceIdOrData !== "undefined") {
      return api.post(`/workspaces/${workspaceIdOrData}/boards`, data);
    }
    return api.post("/boards", workspaceIdOrData || data);
  },
  get: (id) => api.get(`/boards/${id}`),
  update: (id, data) => api.patch(`/boards/${id}`, data),
  remove: (id) => api.delete(`/boards/${id}`),
  activity: (id, params) => api.get(`/boards/${id}/activities`, { params }),
};

export const columnApi = {
  list: (boardId) => api.get(`/boards/${boardId}/columns`),
  create: (boardId, data) => api.post(`/boards/${boardId}/columns`, data),
  update: (columnId, data) => api.patch(`/columns/${columnId}`, data),
  remove: (columnId) => api.delete(`/columns/${columnId}`),
};

export const taskApi = {
  listByColumn: (columnId) => api.get(`/columns/${columnId}/tasks`),
  get: (id) => api.get(`/tasks/${id}`),
  create: (columnId, data) => api.post(`/columns/${columnId}/tasks`, data),
  update: (id, data) => api.patch(`/tasks/${id}`, data),
  move: (id, data) => api.patch(`/tasks/${id}/move`, data),
  assign: (id, data) => api.patch(`/tasks/${id}/assign`, data),
  remove: (id) => api.delete(`/tasks/${id}`),
};

export const commentApi = {
  list: (taskId, params) => api.get(`/tasks/${taskId}/comments`, { params }),
  create: (taskId, data) => api.post(`/tasks/${taskId}/comments`, data),
  remove: (id) => api.delete(`/comments/${id}`),
};

export const notificationApi = {
  list: (params) => api.get("/notifications", { params }),
  getUnreadCount: () => api.get("/notifications/unread-count"),
  markAsRead: (id) => api.patch(`/notifications/${id}/read`),
  markAllAsRead: () => api.patch("/notifications/read-all"),
  remove: (id) => api.delete(`/notifications/${id}`),
};

export const aiApi = {
  generateTasks: (boardId, data, key = undefined) =>
    api.post(`/boards/${boardId}/ai/generate-tasks`, data, key ? { headers: { "Idempotency-Key": key } } : undefined),
  breakdown: (boardId, data) =>
    api.post(`/boards/${boardId}/ai/breakdown`, data),
  summary: (boardId) =>
    api.post(`/boards/${boardId}/ai/summary`),
};
