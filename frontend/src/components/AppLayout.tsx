import { useEffect, useLayoutEffect, useRef } from "react";
import { NavLink, Outlet, useLocation } from "react-router-dom";
import { navigationItems } from "../auth/roles";
import { useAuth, type UserRole } from "../auth/AuthContext";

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
      <p>Your role ({ROLE_LABEL[role]}) cannot open this page. Use the menu at the top to see the pages you can use.</p>
    </div>
  );
}

/** Keeps the highlight behind the active link, so it slides from one page to the next. */
function usePill(pathname: string, role: string) {
  const navRef = useRef<HTMLElement>(null);

  useLayoutEffect(() => {
    const nav = navRef.current;
    if (!nav) return;
    const place = () => {
      const link = nav.querySelector<HTMLElement>(".nav-link.active");
      nav.toggleAttribute("data-ready", link !== null);
      if (!link) return;
      nav.style.setProperty("--pill-x", `${link.offsetLeft}px`);
      nav.style.setProperty("--pill-width", `${link.offsetWidth}px`);
      // On a phone the menu scrolls sideways; keep the active link in the middle.
      nav.scrollTo({ left: link.offsetLeft - (nav.clientWidth - link.offsetWidth) / 2 });
    };
    place();
    // Also runs when the web font arrives and changes the widths.
    const observer = new ResizeObserver(place);
    observer.observe(nav);
    nav.querySelectorAll(".nav-link").forEach((link) => observer.observe(link));
    return () => observer.disconnect();
  }, [pathname, role]);

  return navRef;
}

export function AppLayout() {
  const { username, role, setRole, authMode, logout } = useAuth();
  const { pathname } = useLocation();
  const navRef = usePill(pathname, role);

  // The menu stays in view while scrolling, so a new page has to start at its top.
  useEffect(() => {
    window.scrollTo(0, 0);
  }, [pathname]);

  const visibleItems = navigationItems.filter((item) =>
    item.allowedRoles.includes(role)
  );

  // Pages are also guarded here, not only hidden from the menu: a direct URL must not open a page the role may not use.
  const currentItem = navigationItems.find(
    (item) => pathname === item.path || pathname.startsWith(`${item.path}/`)
  );
  const allowed = !currentItem || currentItem.allowedRoles.includes(role);

  return (
    <div className="app-layout">
      <header className="topbar">
        <div className="topbar-inner">
          <span className="brand">
            Recon<span>IQ</span>
          </span>

          <nav className="topnav" aria-label="Main" ref={navRef}>
            <span className="topnav-pill" aria-hidden="true" />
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

          <div className="topbar-user">
            <span>{username}</span>
            {authMode === "dev" ? (
              <select
                value={role}
                onChange={(event) =>
                  setRole(event.target.value as UserRole)
                }
                aria-label="Switch development role"
              >
                <option value="VIEWER">Viewer</option>
                <option value="REVIEWER">Reviewer</option>
                <option value="ADMIN">Admin</option>
              </select>
            ) : (
              <button type="button" className="topbar-logout" onClick={logout}>
                Log out
              </button>
            )}
          </div>
        </div>
      </header>

      <main className="page-content">
        {allowed ? <Outlet /> : <AccessDenied role={role} />}
      </main>
    </div>
  );
}
