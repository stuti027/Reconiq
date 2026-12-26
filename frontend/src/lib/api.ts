import { AUTH_MODE, endSession, getAccessToken } from "../auth/keycloak";

export type DevRole = "VIEWER" | "REVIEWER" | "ADMIN";

let devIdentity = {
  username: "shravy",
  role: "VIEWER" as DevRole,
};

export function setDevIdentity(username: string, role: DevRole) {
  devIdentity = { username, role };
}

const API_BASE_URL = import.meta.env.VITE_API_URL || "http://localhost:8095";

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
  }

  const send = () => fetch(`${API_BASE_URL}${path}`, { ...options, headers });

  if (AUTH_MODE === "keycloak") {
    headers.set("Authorization", `Bearer ${await getAccessToken()}`);
  }

  let response = await send();

  if (AUTH_MODE === "keycloak" && response.status === 401) {
    headers.set("Authorization", `Bearer ${await getAccessToken(true)}`);
    response = await send();
    // A fresh token was refused too, so the session is no longer usable: back to the login page.
    if (response.status === 401) await endSession();
  }

  if (!response.ok) {
    const errorBody = await response.json().catch(() => null);
    if (AUTH_MODE === "keycloak" && response.status === 403) {
      throw new Error(`Access denied: ${errorBody?.error || "role not allowed"}`);
    }
    throw new Error(
      errorBody?.error || `Request failed with status ${response.status}`
    );
  }

  return response.json() as Promise<T>;
}
