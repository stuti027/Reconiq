import { useCallback } from "react";
import { apiFetch } from "../lib/api";
import { usePolling } from "../lib/usePolling";
import { KpiTile } from "./KpiTile";

interface PingResponse {
  status: string;
}

export function BackendStatus() {
  const fetchPing = useCallback(
    () => apiFetch<PingResponse>("/api/reporting/ping"),
    []
  );

  const { data, loading, error } = usePolling(fetchPing, 30000);

  const value = loading
    ? "Checking..."
    : error
      ? "Unavailable"
      : data?.status === "ok"
        ? "Connected"
        : "Unknown";

  return (
    <KpiTile
      title="Reporting Backend"
      value={value}
      subtitle={error || "GET /api/reporting/ping"}
    />
  );
}
