import { Navigate, useLocation } from "react-router-dom";
import { useAuth } from "../context/AuthContext";
import { FullScreenSpinner } from "../components/ui/Spinner";

export const ProtectedRoute = ({ children }) => {
  const { user, loading, restoreError, restoreSession } = useAuth();
  const location = useLocation();

  if (loading) return <FullScreenSpinner label="Restoring your session…" />;
  if (restoreError) {
    return (
      <main className="grid min-h-screen place-content-center gap-3 p-6 text-center">
        <p role="alert">{restoreError}</p>
        <button type="button" className="underline" onClick={restoreSession}>Retry session restore</button>
      </main>
    );
  }
  if (!user) return <Navigate to="/login" replace state={{ from: location }} />;
  return children;
};

export const PublicOnlyRoute = ({ children }) => {
  const { user, loading } = useAuth();
  if (loading) return <FullScreenSpinner />;
  if (user) return <Navigate to="/dashboard" replace />;
  return children;
};
