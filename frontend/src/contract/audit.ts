// Page 5 (contract 2.10 and section 4): audit trail types and calls.
//
// Source of the data, chosen at build time by VITE_AUDIT_SOURCE:
//   "api"  -> /api/reporting/audit (proxy to Person B's governance-service; needs a signed-in ADMIN, i.e. 7.10)
//   other  -> the mock below, which follows governance-service's exact JSON (its README, 8.5 and 8.6)

import { apiFetch } from "../lib/api";
import { MOCK_AUDIT_RECORDS } from "./auditMock";

export interface AuditRecord {
  id: number;
  occurredAt: string; // UTC instant
  eventType: "USER" | "SYSTEM" | string;
  actor: string | null;
  action: string;
  source: string | null;
  details: string | null;
}

/** governance-service's page: contract 1.5 plus totalRecords and totalPages. */
export interface AuditPage {
  items: AuditRecord[];
  page: number;
  size: number;
  total: number;
  totalRecords: number;
  totalPages: number;
}

export interface AuditVerifyResult {
  checked: number;
  passed: boolean;
  /** Null when all pass, or when the fault is not at one record, for example when the newest records are missing. */
  firstFailedId: number | null;
  problem?:
    | "RECORD_ALTERED"
    | "RECORDS_MISSING"
    | "ORDER_CHANGED"
    | "LINK_BROKEN"
    | "CHAIN_HEAD_INVALID"
    | "HISTORY_ROLLED_BACK"
    | "CHECKPOINT_MISSING"
    | "CHECKPOINT_INVALID"
    | "CHECKPOINT_UNAVAILABLE"
    | "CHECKPOINT_NOT_CONFIGURED"
    | null;
}

export interface AuditSummary {
  total: number;
  approvals: number;
  rejections: number;
  countedRecords: number;
  lastOccurredAt: string | null;
}

/** Filters governance-service accepts. Empty strings mean "all". */
export interface AuditFilters {
  from: string; // UTC instant
  to: string; // UTC instant, exclusive
  eventType: string;
  actor: string;
  source: string;
}

export const NO_AUDIT_FILTERS: AuditFilters = { from: "", to: "", eventType: "", actor: "", source: "" };

export const AUDIT_SOURCE: "api" | "mock" = import.meta.env.VITE_AUDIT_SOURCE === "api" ? "api" : "mock";

function query(filters: AuditFilters, page: number, size: number): string {
  const params = new URLSearchParams();
  for (const [key, value] of Object.entries(filters)) {
    if (value !== "") params.set(key, value);
  }
  params.set("page", String(page));
  params.set("size", String(size));
  return `?${params.toString()}`;
}

// ---- mock: same rules as governance-service (exact-match filters, from inclusive, to exclusive, newest first)

function mockMatches(record: AuditRecord, f: AuditFilters): boolean {
  if (f.eventType && record.eventType !== f.eventType) return false;
  if (f.actor && record.actor !== f.actor) return false;
  if (f.source && record.source !== f.source) return false;
  const at = Date.parse(record.occurredAt);
  if (f.from && at < Date.parse(f.from)) return false;
  if (f.to && at >= Date.parse(f.to)) return false;
  return true;
}

function newestFirst(a: AuditRecord, b: AuditRecord): number {
  return Date.parse(b.occurredAt) - Date.parse(a.occurredAt) || b.id - a.id;
}

function mockPage(filters: AuditFilters, page: number, size: number): AuditPage {
  const matching = MOCK_AUDIT_RECORDS.filter((r) => mockMatches(r, filters)).sort(newestFirst);
  const total = matching.length;
  return {
    items: matching.slice(page * size, page * size + size),
    page,
    size,
    total,
    totalRecords: total,
    totalPages: total === 0 ? 0 : Math.ceil(total / size),
  };
}

const delay = <T,>(value: T) => new Promise<T>((resolve) => window.setTimeout(() => resolve(value), 150));

// ---- the three calls the page uses

export function fetchAuditPage(filters: AuditFilters, page: number, size: number): Promise<AuditPage> {
  if (AUDIT_SOURCE === "api") return apiFetch<AuditPage>(`/api/reporting/audit${query(filters, page, size)}`);
  return delay(mockPage(filters, page, size));
}

export function fetchAuditSummary(): Promise<AuditSummary> {
  if (AUDIT_SOURCE === "api") return apiFetch<AuditSummary>("/api/reporting/audit/summary");
  const all = [...MOCK_AUDIT_RECORDS].sort(newestFirst);
  return delay({
    total: all.length,
    approvals: all.filter((r) => r.action === "APPROVE").length,
    rejections: all.filter((r) => r.action === "REJECT").length,
    countedRecords: all.length,
    lastOccurredAt: all[0]?.occurredAt ?? null,
  });
}

export function runAuditVerify(): Promise<AuditVerifyResult> {
  if (AUDIT_SOURCE === "api") return apiFetch<AuditVerifyResult>("/api/reporting/audit/verify", { method: "POST" });
  return delay({ checked: MOCK_AUDIT_RECORDS.length, passed: true, firstFailedId: null });
}
