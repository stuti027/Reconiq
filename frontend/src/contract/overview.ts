// Response types for Page 1 (contract 2.2-2.5) and the calls that fetch them.

import { apiFetch } from "../lib/api";
import type { KeyCount, Maybe } from "./types";

export interface DayCount {
  day: string;
  count: number;
}

export interface OverviewResponse {
  eventsIngested: Maybe<number>;
  canonicalRows: Maybe<number>;
  unmappedStatuses: Maybe<number>;
  casesBySourcePhase: Maybe<KeyCount[]>;
  resultsByStatus: Maybe<KeyCount[]>;
  agentResolutionRate: Maybe<number>;
  deliveryBacklog: Maybe<{ count: number; oldestAgeSeconds: number | null }>;
  failedLast24h: Maybe<number>;
  transactionsPerDay: Maybe<DayCount[]>;
  matchRate: Maybe<number>;
  closedCases: Maybe<number>;
  generatedAt: string;
}

export interface FunnelStage {
  key: "INGESTED" | "NORMALIZED" | "MATCHED" | "INVESTIGATED" | "RESOLVED" | "CLOSED";
  label: string;
  count: Maybe<number>;
}

export interface FunnelResponse {
  stages: FunnelStage[];
}

export type HealthStatus = "UP" | "DEGRADED" | "DOWN" | "UNKNOWN" | "NOT_BUILT";

export interface ServiceHealth {
  phase: number;
  name: string;
  status: HealthStatus;
  reason: string | null;
  checkedAt: string;
  details: unknown;
}

export interface HealthResponse {
  services: ServiceHealth[];
  cacheSeconds: number;
}

export type RuntimeCounters = Record<
  "phase2" | "phase4",
  Maybe<{ scope: string; metrics: Record<string, unknown> }>
>;

export const fetchOverview = () => apiFetch<OverviewResponse>("/api/reporting/overview");
export const fetchFunnel = () => apiFetch<FunnelResponse>("/api/reporting/funnel");
export const fetchHealth = () => apiFetch<HealthResponse>("/api/reporting/health");
export const fetchRuntimeCounters = () => apiFetch<RuntimeCounters>("/api/reporting/runtime-counters");
