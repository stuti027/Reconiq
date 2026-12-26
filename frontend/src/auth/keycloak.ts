// Part 7.10: the Keycloak client for the dashboard (public client, Authorization Code flow with PKCE S256).
//
// Settings, read at build time (defaults are the local Keycloak from docker-compose.keycloak.yml):
//   VITE_KEYCLOAK_URL        http://localhost:8180
//   VITE_KEYCLOAK_REALM      reconiq
//   VITE_KEYCLOAK_CLIENT_ID  reconiq-dashboard

import Keycloak from "keycloak-js";

export const keycloak = new Keycloak({
  url: import.meta.env.VITE_KEYCLOAK_URL || "http://localhost:8180",
  realm: import.meta.env.VITE_KEYCLOAK_REALM || "reconiq",
  clientId: import.meta.env.VITE_KEYCLOAK_CLIENT_ID || "reconiq-dashboard",
});

/** Refresh the access token when it has less than this many seconds left. */
const MIN_VALIDITY_SECONDS = 30;

let initPromise: Promise<boolean> | null = null;

// Set just before leaving for Keycloak, so a real sign-in return can be told apart from a reload.
const LOGIN_PENDING_KEY = "reconiq.loginPending";
let returnedFromLogin = false;

/** Goes to the Keycloak sign-in page, then back to `path`. */
export function goToLogin(path: string): Promise<void> {
  sessionStorage.setItem(LOGIN_PENDING_KEY, "1");
  return keycloak.login({ redirectUri: `${window.location.origin}${path}` });
}

/** True when this page load is the return from the sign-in page. */
export function cameFromLogin(): boolean {
  return returnedFromLogin;
}

/**
 * Starts Keycloak once (React StrictMode runs effects twice; a second init would throw).
 * "check-sso" means: find out whether the user is already signed in, but never force the sign-in page.
 * The check runs in a hidden iframe (public/silent-check-sso.html), so the dashboard does not reload.
 * Resolves to true when the user is signed in.
 */
export function initKeycloak(): Promise<boolean> {
  if (!initPromise) {
    // Read before init(), which removes the sign-in code from the address.
    returnedFromLogin =
      sessionStorage.getItem(LOGIN_PENDING_KEY) !== null && /[#&]code=/.test(window.location.hash);
    sessionStorage.removeItem(LOGIN_PENDING_KEY);
    initPromise = keycloak.init({
      onLoad: "check-sso",
      pkceMethod: "S256",
      silentCheckSsoRedirectUri: `${window.location.origin}/silent-check-sso.html`,
      checkLoginIframe: false,
    });
    // Silent refresh: renew the token in the background as it expires, so an idle page stays signed in.
    keycloak.onTokenExpired = () => {
      keycloak.updateToken(MIN_VALIDITY_SECONDS).catch(() => {
        // Refresh failed (session ended in Keycloak). The next API call sees no token and asks to sign in.
        keycloak.clearToken();
      });
    };
  }
  return initPromise;
}

/** A token valid for at least MIN_VALIDITY_SECONDS more, refreshing it first if needed; null when signed out. */
export async function currentToken(): Promise<string | null> {
  if (!keycloak.authenticated) {
    return null;
  }
  try {
    await keycloak.updateToken(MIN_VALIDITY_SECONDS);
    return keycloak.token ?? null;
  } catch {
    keycloak.clearToken();
    return null;
  }
}
