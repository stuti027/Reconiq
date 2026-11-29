import { NavLink, Outlet } from "react-router-dom";
import { navigationItems } from "../auth/roles";
import { useAuth } from "../auth/AuthContext";

export function AppLayout() {
  const { username, role, setRole } = useAuth();

  const visibleItems = navigationItems.filter((item) =>
    item.allowedRoles.includes(role)
  );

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

          <div className="topbar-user">
            <span>{username}</span>
            <select
              value={role}
              onChange={(event) =>
                setRole(event.target.value as "VIEWER" | "REVIEWER" | "ADMIN")
              }
              aria-label="Switch development role"
            >
              <option value="VIEWER">Viewer</option>
              <option value="REVIEWER">Reviewer</option>
              <option value="ADMIN">Admin</option>
            </select>
          </div>
        </header>

        <main className="page-content">
          <Outlet />
        </main>
      </div>
    </div>
  );
}
