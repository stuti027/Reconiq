export type DevRole = "VIEWER" | "REVIEWER" | "ADMIN";

let devIdentity = {
  username: "shravy",
  role: "VIEWER" as DevRole,
};

export function setDevIdentity(username: string, role: DevRole) {
  devIdentity = { username, role };
}

const API_BASE_URL = import.meta.env.VITE_API_URL || "http://localhost:8095";
const AUTH_MODE = import.meta.env.VITE_AUTH_MODE || "dev";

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

  const response = await fetch(`${API_BASE_URL}${path}`, {
    ...options,
    headers,
  });

  if (!response.ok) {
    const errorBody = await response.json().catch(() => null);
    throw new Error(
      errorBody?.error || `Request failed with status ${response.status}`
    );
  }

  return response.json() as Promise<T>;
}
