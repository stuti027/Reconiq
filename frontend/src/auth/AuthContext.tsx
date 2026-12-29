import { createContext, useContext } from "react";

export type UserRole = "VIEWER" | "REVIEWER" | "ADMIN";

/**
 * loading     Keycloak mode: finding out whether the user is signed in.
 * signed-out  Keycloak mode: no session (never signed in, signed out, or the session ended).
 * signed-in   A user and role are known. Dev mode is always signed in.
 * error       Keycloak mode: the sign-in server or the reporting API could not be reached.
 */
export type AuthStatus = "loading" | "signed-out" | "signed-in" | "error";

export interface AuthContextType {
  authMode: "dev" | "keycloak";
  status: AuthStatus;
  username: string;
  role: UserRole;
  /** Dev mode role switcher. Does nothing in Keycloak mode, where the role comes from the token. */
  setRole: (role: UserRole) => void;
  /** Keycloak mode: go to the Keycloak sign-in page, then come back to `returnTo` (default /overview). */
  login: (returnTo?: string) => void;
  /** Keycloak mode: end the Keycloak session and come back to /login. */
  logout: () => void;
  /** True when the user was sent back to Sign in because the session ended (401), not on a first visit. */
  sessionExpired: boolean;
  /** True once after returning from the Keycloak sign-in page, never after a reload or token refresh. */
  justLoggedIn: boolean;
  clearJustLoggedIn: () => void;
  error: string | null;
  retry: () => void;
}

export const AuthContext = createContext<AuthContextType | undefined>(undefined);

export function useAuth(): AuthContextType {
  const context = useContext(AuthContext);

  if (!context) {
    throw new Error("useAuth must be used within an AuthProvider");
  }

  return context;
}
