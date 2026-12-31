// Page 4 (contract 3.5-3.7): review queue types and calls.
//
// Source of the data, chosen at build time by VITE_REVIEW_SOURCE:
//   "api"  -> the 7.5.1 reporting-service proxy
//   other  -> the mock, which uses the same JSON shapes

import { apiFetch } from "../lib/api";
import { isUnavailable, type Maybe, type PageResult } from "./types";
import { mockApprove, mockHistory, mockKpis, mockQueue, mockReject, mockReopen } from "./reviewMock";

export const REVIEW_SOURCE: "api" | "mock" = import.meta.env.VITE_REVIEW_SOURCE === "api" ? "api" : "mock";

export const REVIEW_ACTIONS = [
  "FEE_WRITE_OFF",
  "LEDGER_ADJUSTMENT",
  "RETRY_SETTLEMENT",
  "MANUAL_ESCALATION",
] as const;

export type ReviewAction = (typeof REVIEW_ACTIONS)[number];

/** Read-only auto-resolve limits shown on the page. Not editable and not sent to the API. */
export const AUTO_RESOLVE_LIMITS = {
  amount: "10.00",
  confidence: "0.75",
} as const;

export interface CitedEvidence {
  kind: string;
  refId: string;
}

export interface ReviewCase {
  caseId: string;
  state?: string | null;
  discrepancy?: { value?: string | null; currency?: string | null } | null;
  discrepancyAmount?: string | number | null;
  currency?: string | null;
  reason?: string | null;
  waitingSeconds?: number | null;
  rootCause?: string | null;
  citedEvidence?: CitedEvidence[] | null;
}

export type ReviewQueue = PageResult<ReviewCase>;

export interface ReviewHistoryEntry {
  caseId?: string | null;
  fromState?: string | null;
  toState?: string | null;
  action?: string | null;
  actor?: string | null;
  reason?: string | null;
  transitionedAt?: string | null;
}

export interface ReviewHistory {
  snapshot?: { caseId?: string; state?: string } | null;
  auditEntries?: ReviewHistoryEntry[] | null;
}

export interface ReviewKpis {
  waiting: Maybe<number>;
  oldestWaitingSeconds: Maybe<number>;
  autoResolved: Maybe<number>;
  approved: Maybe<number>;
  rejected: Maybe<number>;
}

export interface ApproveRequest {
  action: ReviewAction;
  notes: string;
}

export interface RejectRequest {
  notes: string;
  closeImmediately: false;
}

export interface ReopenRequest {
  reason: string;
}

export interface ReviewCounts {
  autoResolved: number;
  approved: number;
  rejected: number;
}

/** Decisions so far. The mock has its own numbers, so it returns null. */
export function fetchReviewCounts(): Promise<ReviewCounts | null> {
  return REVIEW_SOURCE === "api" ? apiFetch<ReviewCounts>("/api/reporting/review/counts") : Promise.resolve(null);
}

const NOT_REPORTED: Maybe<number> = { available: false, reason: "PHASE5_NOT_PERSISTED" };

const delay = <T,>(value: T) => new Promise<T>((resolve) => window.setTimeout(() => resolve(value), 150));

export function fetchReviewQueue(page: number, size: number): Promise<ReviewQueue | { available: false; reason: string }> {
  if (REVIEW_SOURCE === "api") {
    return apiFetch(`/api/reporting/review/queue?page=${page}&size=${size}`);
  }
  return delay(mockQueue(page, size));
}

export function fetchReviewHistory(caseId: string): Promise<ReviewHistory> {
  if (REVIEW_SOURCE === "api") {
    return apiFetch(`/api/reporting/review/${encodeURIComponent(caseId)}/history`);
  }
  return delay(mockHistory(caseId));
}

export function approveReview(caseId: string, body: ApproveRequest, actor: string): Promise<unknown> {
  if (REVIEW_SOURCE === "api") {
    return apiFetch(`/api/reporting/review/${encodeURIComponent(caseId)}/approve`, {
      method: "POST",
      body: JSON.stringify({ action: body.action, notes: body.notes }),
    });
  }
  return delay(mockApprove(caseId, body.action, body.notes, actor));
}

export function rejectReview(caseId: string, body: RejectRequest, actor: string): Promise<unknown> {
  if (REVIEW_SOURCE === "api") {
    return apiFetch(`/api/reporting/review/${encodeURIComponent(caseId)}/reject`, {
      method: "POST",
      body: JSON.stringify({ notes: body.notes, closeImmediately: false }),
    });
  }
  return delay(mockReject(caseId, body.notes, actor));
}

export function reopenReview(caseId: string, body: ReopenRequest, actor: string): Promise<unknown> {
  if (REVIEW_SOURCE === "api") {
    return apiFetch(`/api/reporting/review/${encodeURIComponent(caseId)}/reopen`, {
      method: "POST",
      body: JSON.stringify({ reason: body.reason }),
    });
  }
  return delay(mockReopen(caseId, body.reason, actor));
}

/** KPI values that can be read from the queue. Counts Phase 5 does not return stay unavailable. */
export function kpisFromQueue(queue: ReviewQueue | { available: false; reason: string } | null, counts: ReviewCounts | null = null): ReviewKpis | null {
  if (!queue) return null;
  if (isUnavailable(queue)) {
    return {
      waiting: queue,
      oldestWaitingSeconds: queue,
      autoResolved: queue,
      approved: queue,
      rejected: queue,
    };
  }
  if (REVIEW_SOURCE === "mock") return mockKpis();
  const oldest = queue.items.find((item) => item.waitingSeconds != null)?.waitingSeconds;
  return {
    waiting: queue.total,
    oldestWaitingSeconds: oldest == null ? { available: false, reason: "NO_DATA_YET" } : oldest,
    autoResolved: counts?.autoResolved ?? NOT_REPORTED,
    approved: counts?.approved ?? NOT_REPORTED,
    rejected: counts?.rejected ?? NOT_REPORTED,
  };
}
