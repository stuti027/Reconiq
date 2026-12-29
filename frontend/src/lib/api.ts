export type DevRole = "VIEWER" | "REVIEWER" | "ADMIN";

let devIdentity = {
  username: "shravy",
  role: "VIEWER" as DevRole,
};

export function setDevIdentity(username: string, role: DevRole) {
  devIdentity = { username, role };
}

const API_BASE_URL = import.meta.env.VITE_API_URL || "http://localhost:8095";

/** "keycloak" signs in through Keycloak and sends a bearer token; anything else is dev mode (X-Dev-User). */
export const AUTH_MODE: "dev" | "keycloak" = import.meta.env.VITE_AUTH_MODE === "keycloak" ? "keycloak" : "dev";

/**
 * Any answer that is not 2xx. `status` lets callers tell "sign in again" (401) apart from
 * "signed in, but not allowed" (403).
 */
export class ApiError extends Error {
  readonly status: number;

  constructor(message: string, status: number) {
    super(message);
    this.name = "ApiError";
    this.status = status;
  }
}

/** Gives a fresh access token, or null when the session has ended. Set by the auth layer in Keycloak mode. */
type TokenProvider = () => Promise<string | null>;

let tokenProvider: TokenProvider | null = null;
let onUnauthorized: (() => void) | null = null;

/**
 * Keycloak mode only. The auth layer registers how to get a token and what to do when the API says 401.
 * Tokens are never stored here or hard-coded; each call asks for the current one.
 */
export function configureApiAuth(provider: TokenProvider, unauthorized: () => void) {
  tokenProvider = provider;
  onUnauthorized = unauthorized;
}

export async function apiFetch<T>(
  path: string,
  options: RequestInit = {}
): Promise<T> {
  const headers = new Headers(options.headers);

  headers.set("Content-Type", "application/json");

  if (AUTH_MODE === "dev") {
    headers.set(
      "X-Dev-User",
      `${devIdentity.username}|${devIdentity.role}`
    );
  } else {
    const token = tokenProvider ? await tokenProvider() : null;
    if (!token) {
      onUnauthorized?.();
      throw new ApiError("Your session has ended. Sign in again.", 401);
    }
    headers.set("Authorization", `Bearer ${token}`);
  }

  const response = await fetch(`${API_BASE_URL}${path}`, {
    ...options,
    headers,
  });

  if (!response.ok) {
    const errorBody = await response.json().catch(() => null);
    if (response.status === 401 && AUTH_MODE === "keycloak") {
      // The token was refused: the session is over, so send the user back to Sign in.
      onUnauthorized?.();
      throw new ApiError("Your session has ended. Sign in again.", 401);
    }
    if (response.status === 403) {
      // Signed in, but this role may not do it. Not a login failure.
      throw new ApiError("Access denied: your role is not allowed to do this.", 403);
    }
    throw new ApiError(
      errorBody?.error || `Request failed with status ${response.status}`,
      response.status
    );
  }

  return response.json() as Promise<T>;
}
