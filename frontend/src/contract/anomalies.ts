// Response types for the Anomalies section (contract 2.12) and the calls that fetch them.

import { apiFetch } from "../lib/api";
import type { KeyCount, Maybe, Money, PageResult } from "./types";

export interface ScoreBucket {
  from: number;
  to: number;
  flagged: number;
  notFlagged: number;
}

/** Every number counts a transaction once, by its latest result. */
export interface AnomalyStats {
  scored: number;
  flagged: number;
  anomalyRate: number;
  flaggedByPattern: number;
  flaggedByScoreOnly: number;
  scoreDistribution: ScoreBucket[];
  byPattern: KeyCount[];
  topMerchants: KeyCount[];
  lastScoredAt: string;
}

export interface AnomaliesSummary {
  casesFromAnomalies: Maybe<number>;
  anomalies: Maybe<AnomalyStats>;
}

export interface AnomalyRow {
  eventId: string;
  transactionId: string;
  source: string;
  merchantId: string | null;
  amount: Money | null;
  eventTimestamp: string;
  anomalyScore: number | null;
  patternScore: number | null;
  isAnomaly: boolean;
  patternCodes: string[];
  scoredAt: string;
}

export interface AnomalyResult {
  anomalyId: number;
  anomalyScore: number | null;
  patternScore: number | null;
  isAnomaly: boolean;
  detectionMethod: string;
  patternCodes: string[];
  modelVersion: string | null;
  scoredAt: string;
}

export interface AnomalyDetail {
  transaction: AnomalyRow;
  results: AnomalyResult[];
  cases: Maybe<{ caseId: string; status: string; resultStatus: string | null }[]>;
}

/** Empty strings mean "all". */
export interface AnomalyFilters {
  flagged: "" | "true" | "false";
  pattern: string;
  q: string;
}

const PATTERN_LABEL: Record<string, string> = {
  DBSCAN_NOISE: "Fits no cluster",
  UNUSUAL_AMOUNT: "Unusual amount",
  HIGH_TRANSACTION_VELOCITY: "Rapid repeat payments",
  HIGH_TRANSACTION_AMOUNT: "Very large amount",
  DESTINATION_HIGH_VELOCITY: "Busy receiver",
  DESTINATION_HIGH_HISTORY: "Receiver with long history",
};

export const PATTERN_CODES = Object.keys(PATTERN_LABEL);

/** A code Phase 6 adds later is shown as it is. */
export const patternLabel = (code: string) => PATTERN_LABEL[code] ?? code;

export const fetchAnomaliesSummary = () => apiFetch<AnomaliesSummary>("/api/reporting/anomalies/stats");

export function fetchAnomalies(filters: AnomalyFilters, page: number, size: number) {
  const params = new URLSearchParams({ page: String(page), size: String(size) });
  for (const [key, value] of Object.entries(filters)) {
    if (value) params.set(key, value);
  }
  return apiFetch<PageResult<AnomalyRow>>(`/api/reporting/anomalies?${params}`);
}

export const fetchAnomalyDetail = (eventId: string) =>
  apiFetch<AnomalyDetail>(`/api/reporting/anomalies/${encodeURIComponent(eventId)}`);
