import { Navigate, useLocation } from "react-router-dom";
import { useAuth } from "../auth/AuthContext";
import "./Login.css";

/** Where to go after signing in: the page the user first asked for, or the Overview. */
function returnPath(state: unknown): string {
  const from = (state as { from?: unknown } | null)?.from;
  return typeof from === "string" && from.startsWith("/") && from !== "/login" ? from : "/overview";
}

/**
 * Part 7.10 landing page. The username and password form is Keycloak's own page; this page only explains
 * where the user is and sends them there. Dev mode has no sign-in, so it goes straight to the dashboard.
 */
export default function Login() {
  const { authMode, status, login, sessionExpired, error, retry } = useAuth();
  const location = useLocation();
  const target = returnPath(location.state);

  if (authMode === "dev" || status === "signed-in") {
    return <Navigate to={target} replace />;
  }

  return (
    <div className="login-page">
      <div className="login-card">
        <div className="login-brand">
          <h1>ReconIQ</h1>
          <span>Financial Intelligence</span>
        </div>

        {status === "loading" && <p className="login-text">Checking your sign-in…</p>}

        {status === "error" && (
          <>
            <p className="login-alert login-alert-error" role="alert">
              {error ?? "Something went wrong while signing in."}
            </p>
            <button type="button" className="button primary login-button" onClick={retry}>
              Try again
            </button>
          </>
        )}

        {status === "signed-out" && (
          <>
            {sessionExpired && (
              <p className="login-alert" role="status">
                Your session has ended. Sign in again to continue.
              </p>
            )}
            <p className="login-text">Sign in to the reconciliation dashboard.</p>
            <button type="button" className="button primary login-button" onClick={() => login(target)}>
              Sign in
            </button>
            <p className="login-hint">You will be taken to the ReconIQ sign-in page and brought back here.</p>
          </>
        )}
      </div>
    </div>
  );
}
