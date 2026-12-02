import { createContext, useContext, useEffect, useState, useCallback } from "react";
import { authApi, clearToken, getToken } from "../lib/api";
import { connectSocket, disconnectSocket } from "../lib/socket";

const AuthContext = createContext(null);

export const AuthProvider = ({ children }) => {
  const [user, setUser] = useState(null);
  const [loading, setLoading] = useState(true);

  const [restoreError, setRestoreError] = useState(null);

  const restoreSession = useCallback(async () => {
    if (!getToken()) {
      setLoading(false);
      return;
    }
    setLoading(true);
    setRestoreError(null);
    try {
      setUser(await authApi.me());
      connectSocket();
    } catch (error) {
      if (getToken()) setRestoreError(error.message);
    } finally {
      setLoading(false);
    }
  }, []);

  useEffect(() => {
    void restoreSession();
  }, [restoreSession]);

  const handleAuth = useCallback(({ user }) => {
    setUser(user);
    setRestoreError(null);
    connectSocket();
    return user;
  }, []);

  const login = useCallback(
    async (data) => handleAuth(await authApi.login(data)),
    [handleAuth]
  );

  const register = useCallback(
    async (data) => handleAuth(await authApi.register(data)),
    [handleAuth]
  );

  const loginWithGoogle = useCallback(
    async (idToken) => handleAuth(await authApi.google(idToken)),
    [handleAuth]
  );

  const logout = useCallback(() => {
    authApi.logout();
    clearToken();
    disconnectSocket();
    setUser(null);
  }, []);

  const updateUser = useCallback((updatedUser) => {
    setUser(updatedUser);
  }, []);

  return (
    <AuthContext.Provider value={{ user, loading, restoreError, restoreSession, login, register, logout, loginWithGoogle, updateUser }}>
      {children}
    </AuthContext.Provider>
  );
};

export const useAuth = () => {
  const ctx = useContext(AuthContext);
  if (!ctx) throw new Error("useAuth must be used within AuthProvider");
  return ctx;
};
