import Keycloak from "keycloak-js";
import type { UserRole } from "./AuthContext";

export const AUTH_MODE = import.meta.env.VITE_AUTH_MODE || "dev";

// Public client settings (no secret). They match docker/keycloak/reconiq-realm.json.
// Created on first use, so development mode never touches Keycloak.
let instance: Keycloak | undefined;

function client(): Keycloak {
  instance ??= new Keycloak({
    url: import.meta.env.VITE_KEYCLOAK_URL || "http://localhost:8180",
    realm: import.meta.env.VITE_KEYCLOAK_REALM || "reconiq",
    clientId: import.meta.env.VITE_KEYCLOAK_CLIENT_ID || "reconiq-dashboard",
  });
  return instance;
}

// Set just before leaving for Keycloak, so a real login return can be told apart from a reload.
const LOGIN_PENDING_KEY = "reconiq.loginPending";

export interface SessionStart {
  authenticated: boolean;
  returnedFromLogin: boolean;
}

let sessionStart: Promise<SessionStart> | undefined;

/** Runs once per page load (React StrictMode mounts twice). Tokens stay in memory only. */
export function startSession(): Promise<SessionStart> {
  sessionStart ??= (async () => {
    const hasLoginCode = /[#&]code=/.test(window.location.hash);
    const loginPending = sessionStorage.getItem(LOGIN_PENDING_KEY) !== null;
    sessionStorage.removeItem(LOGIN_PENDING_KEY);

    const authenticated = await client().init({
      onLoad: "check-sso",
      pkceMethod: "S256",
      silentCheckSsoRedirectUri: `${window.location.origin}/silent-check-sso.html`,
      checkLoginIframe: false,
      messageReceiveTimeout: 5000,
    });

    return {
      authenticated,
      returnedFromLogin: authenticated && hasLoginCode && loginPending,
    };
  })();
  return sessionStart;
}

export function redirectToLogin(returnPath: string): Promise<void> {
  sessionStorage.setItem(LOGIN_PENDING_KEY, "1");
  return client().login({ redirectUri: `${window.location.origin}${returnPath}` });
}

export function redirectToLogout(): Promise<void> {
  return client().logout({ redirectUri: `${window.location.origin}/login` });
}

/** onChange fires after a token refresh; onEnd fires when Keycloak has ended the session. */
export function watchSession(onChange: () => void, onEnd: () => void) {
  const keycloak = client();
  keycloak.onAuthRefreshSuccess = onChange;
  keycloak.onAuthLogout = onEnd;
  keycloak.onTokenExpired = () => {
    // A rejected refresh ends the session through onAuthLogout; a network failure is retried by the next request.
    keycloak.updateToken(30).catch(() => undefined);
  };
}

/** A token that is valid for at least 30 seconds. forceRefresh gets a new one regardless. */
export async function getAccessToken(forceRefresh = false): Promise<string> {
  const keycloak = client();
  try {
    await keycloak.updateToken(forceRefresh ? -1 : 30);
  } catch {
    throw new Error("Your session could not be refreshed. Try again.");
  }
  if (!keycloak.token) throw new Error("Your session has ended.");
  return keycloak.token;
}

export function endSession(): Promise<void> {
  return client().clearToken();
}

function roleNames(claim: unknown): string[] {
  if (typeof claim === "string") return [claim];
  return Array.isArray(claim) ? claim.filter((name) => typeof name === "string") : [];
}

/** Same rules as reporting-service (JwtCurrentUser, TokenRoles). The backend still verifies every request. */
export function readIdentity(): { username: string; role: UserRole } {
  const token = client().tokenParsed;
  const roles = roleNames(token?.roles ?? token?.realm_access?.roles);
  const role = roles.includes("ADMIN") ? "ADMIN" : roles.includes("REVIEWER") ? "REVIEWER" : "VIEWER";
  return { username: token?.preferred_username || token?.sub || "", role };
}
