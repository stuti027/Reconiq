import { useEffect } from "react";
import { Navigate, Outlet, useLocation } from "react-router-dom";
import { useAuth } from "./AuthContext";
import "../pages/Login.css";

const MATCHED_MS = 1100;

function Matched({ onDone }: { onDone: () => void }) {
  useEffect(() => {
    const timer = window.setTimeout(onDone, MATCHED_MS);
    return () => window.clearTimeout(timer);
    // onDone changes with every provider render; the timer must run once.
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, []);

  return (
    <div className="login-matched" role="status">
      <span>Matched ✓</span>
    </div>
  );
}

export function RequireAuth() {
  const { status, justLoggedIn, clearJustLoggedIn } = useAuth();
  const location = useLocation();

  if (status === "loading") return <div className="auth-checking">Checking your sign-in…</div>;
  if (status !== "signed-in") {
    return <Navigate to="/login" replace state={{ from: location.pathname + location.search }} />;
  }
  if (justLoggedIn) return <Matched onDone={clearJustLoggedIn} />;
  return <Outlet />;
}
