import { Navigate, NavLink, Outlet, useLocation } from "react-router-dom";
import { navigationItems } from "../auth/roles";
import { useAuth, type UserRole } from "../auth/AuthContext";
import "../pages/Login.css";

const ROLE_LABEL: Record<UserRole, string> = {
  VIEWER: "Viewer",
  REVIEWER: "Reviewer",
  ADMIN: "Admin",
};

/** Shown instead of a page the signed-in role may not open (e.g. a viewer typing /audit into the address bar). */
function AccessDenied({ role }: { role: UserRole }) {
  return (
    <div className="access-denied">
      <h1>Access denied</h1>
      <p>
        Your role ({ROLE_LABEL[role]}) cannot open this page. Use the menu on the left to see the pages you can use.
      </p>
    </div>
  );
}

export function AppLayout() {
  const { authMode, status, username, role, setRole, logout } = useAuth();
  const location = useLocation();

  // Keycloak mode: every dashboard page needs a signed-in user. Remember where they were going.
  if (status === "loading") {
    return <div className="auth-checking">Checking your sign-in…</div>;
  }
  if (status !== "signed-in") {
    return <Navigate to="/login" replace state={{ from: location.pathname + location.search }} />;
  }

  const visibleItems = navigationItems.filter((item) =>
    item.allowedRoles.includes(role)
  );

  // Pages are also guarded here, not only hidden from the menu: a direct URL must not open a page the role may not use.
  const currentItem = navigationItems.find(
    (item) => location.pathname === item.path || location.pathname.startsWith(`${item.path}/`)
  );
  const allowed = !currentItem || currentItem.allowedRoles.includes(role);

  return (
    <div className="app-layout">
      <aside className="sidebar">
        <div className="sidebar-brand">
          <h2>ReconIQ</h2>
          <span>Financial Intelligence</span>
        </div>

        <nav className="sidebar-nav">
          {visibleItems.map((item) => (
            <NavLink
              key={item.path}
              to={item.path}
              className={({ isActive }) =>
                isActive ? "nav-link active" : "nav-link"
              }
            >
              {item.label}
            </NavLink>
          ))}
        </nav>

        <div className="sidebar-footer">
          <span>Phase 7 Dashboard</span>
        </div>
      </aside>

      <div className="main-area">
        <header className="topbar">
          <div>
            <span className="topbar-label">Workspace</span>
            <strong>Reconciliation Dashboard</strong>
          </div>

          {authMode === "dev" ? (
            <div className="topbar-user">
              <span>{username}</span>
              <select
                value={role}
                onChange={(event) => setRole(event.target.value as UserRole)}
                aria-label="Switch development role"
              >
                <option value="VIEWER">Viewer</option>
                <option value="REVIEWER">Reviewer</option>
                <option value="ADMIN">Admin</option>
              </select>
            </div>
          ) : (
            <div className="topbar-user">
              <span>{username}</span>
              <span className="topbar-role">{ROLE_LABEL[role]}</span>
              <button type="button" className="button ghost" onClick={logout}>
                Sign out
              </button>
            </div>
          )}
        </header>

        <main className="page-content">
          {allowed ? <Outlet /> : <AccessDenied role={role} />}
        </main>
      </div>
    </div>
  );
}
