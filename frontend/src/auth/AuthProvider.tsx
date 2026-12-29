import {
  useCallback,
  useEffect,
  useMemo,
  useState,
  type ReactNode,
} from "react";
import { ApiError, AUTH_MODE, apiFetch, configureApiAuth, setDevIdentity } from "../lib/api";
import { AuthContext, type AuthContextType, type AuthStatus, type UserRole } from "./AuthContext";
import { cameFromLogin, currentToken, goToLogin, initKeycloak, keycloak } from "./keycloak";

/** GET /api/reporting/me (contract 2.11). */
interface Me {
  username: string;
  role: UserRole;
  authMode: string;
}

interface AuthProviderProps {
  children: ReactNode;
}

export function AuthProvider({ children }: AuthProviderProps) {
  return AUTH_MODE === "keycloak" ? (
    <KeycloakAuthProvider>{children}</KeycloakAuthProvider>
  ) : (
    <DevAuthProvider>{children}</DevAuthProvider>
  );
}

/** Dev mode, unchanged from 7.0.3: a fixed user and a role switcher, sent as X-Dev-User. */
function DevAuthProvider({ children }: AuthProviderProps) {
  const [username] = useState("shravy");
  const [role, setRole] = useState<UserRole>("VIEWER");

  useEffect(() => {
    setDevIdentity(username, role);
  }, [username, role]);

  const value = useMemo<AuthContextType>(
    () => ({
      authMode: "dev",
      status: "signed-in",
      username,
      role,
      setRole,
      login: () => undefined,
      logout: () => undefined,
      sessionExpired: false,
      justLoggedIn: false,
      clearJustLoggedIn: () => undefined,
      error: null,
      retry: () => undefined,
    }),
    [username, role]
  );

  return <AuthContext.Provider value={value}>{children}</AuthContext.Provider>;
}

/**
 * Keycloak mode. The token proves who the user is; the user chip and menu come from /api/reporting/me,
 * so they always match the role the API enforces.
 */
function KeycloakAuthProvider({ children }: AuthProviderProps) {
  const [status, setStatus] = useState<AuthStatus>("loading");
  const [username, setUsername] = useState("");
  const [role, setRole] = useState<UserRole>("VIEWER");
  const [sessionExpired, setSessionExpired] = useState(false);
  const [justLoggedIn, setJustLoggedIn] = useState(false);
  const [error, setError] = useState<string | null>(null);

  const endSession = useCallback(() => {
    keycloak.clearToken();
    setStatus("signed-out");
    setSessionExpired(true);
  }, []);

  useEffect(() => {
    configureApiAuth(currentToken, endSession);
  }, [endSession]);

  useEffect(() => {
    let cancelled = false;

    async function start() {
      let authenticated: boolean;
      try {
        authenticated = await initKeycloak();
      } catch {
        if (!cancelled) {
          setError("The sign-in server (Keycloak) could not be reached.");
          setStatus("error");
        }
        return;
      }
      if (!authenticated) {
        if (!cancelled) setStatus("signed-out");
        return;
      }
      try {
        const me = await apiFetch<Me>("/api/reporting/me");
        if (cancelled) return;
        setUsername(me.username);
        setRole(me.role);
        setSessionExpired(false);
        setJustLoggedIn(cameFromLogin());
        setStatus("signed-in");
      } catch (e) {
        if (cancelled) return;
        if (e instanceof ApiError && e.status === 401) {
          // endSession() already moved to signed-out.
          return;
        }
        setError("Signed in, but the reporting service could not be reached.");
        setStatus("error");
      }
    }

    void start();
    return () => {
      cancelled = true;
    };
  }, []);

  const login = useCallback((returnTo?: string) => {
    const target = returnTo && returnTo.startsWith("/") && returnTo !== "/login" ? returnTo : "/overview";
    goToLogin(target).catch(() => {
      setError("The sign-in server (Keycloak) could not be reached.");
      setStatus("error");
    });
  }, []);

  const clearJustLoggedIn = useCallback(() => setJustLoggedIn(false), []);

  const logout = useCallback(() => {
    void keycloak.logout({ redirectUri: `${window.location.origin}/login` });
  }, []);

  // A Keycloak client can be started only once per page, so trying again means loading the page again.
  // An existing Keycloak session is picked up silently, so this does not ask for the password again.
  const retry = useCallback(() => window.location.reload(), []);

  const value = useMemo<AuthContextType>(
    () => ({
      authMode: "keycloak",
      status,
      username,
      role,
      setRole: () => undefined,
      login,
      logout,
      sessionExpired,
      justLoggedIn,
      clearJustLoggedIn,
      error,
      retry,
    }),
    [status, username, role, login, logout, sessionExpired, justLoggedIn, clearJustLoggedIn, error, retry]
  );

  return <AuthContext.Provider value={value}>{children}</AuthContext.Provider>;
}

