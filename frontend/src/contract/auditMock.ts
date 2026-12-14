// Mock audit records for Page 5 until login (7.10) lets the page read governance-service for real.
// Same fields and rules as governance-service's README (8.5): USER records have an actor and no source; SYSTEM
// records have a source and no actor. Only the actions Phase 8.4 records appear. Case ids are the dev database's.

import type { AuditRecord } from "./audit";

export const MOCK_AUDIT_RECORDS: AuditRecord[] = [
  { id: 1, occurredAt: "2026-12-14T03:30:02Z", eventType: "USER", actor: "admin", action: "LOGIN", source: null, details: null },
  { id: 2, occurredAt: "2026-12-14T03:32:10Z", eventType: "SYSTEM", actor: null, action: "AUTO_RESOLVE", source: "reporting-service", details: "caseId=seed-fee-001" },
  { id: 3, occurredAt: "2026-12-14T03:41:55Z", eventType: "USER", actor: "reviewer", action: "LOGIN", source: null, details: null },
  { id: 4, occurredAt: "2026-12-14T03:44:07Z", eventType: "USER", actor: "reviewer", action: "APPROVE", source: null, details: "caseId=seed-split-001" },
  { id: 5, occurredAt: "2026-12-14T03:50:31Z", eventType: "USER", actor: "reviewer", action: "REJECT", source: null, details: "caseId=seed-curr-001" },
  { id: 6, occurredAt: "2026-12-14T03:58:12Z", eventType: "USER", actor: "reviewer", action: "REOPEN", source: null, details: "caseId=seed-curr-001" },
  { id: 7, occurredAt: "2026-12-14T04:05:44Z", eventType: "SYSTEM", actor: null, action: "APPROVE", source: "reporting-service", details: "caseId=seed-anom-001; reviewer=reviewer" },
  { id: 8, occurredAt: "2026-12-14T04:12:19Z", eventType: "USER", actor: "admin", action: "ADMIN_ACTION", source: null, details: "POST /api/admin/audit/verify" },
  { id: 9, occurredAt: "2026-12-14T04:20:03Z", eventType: "USER", actor: "viewer", action: "LOGIN", source: null, details: null },
  { id: 10, occurredAt: "2026-12-14T04:41:07Z", eventType: "USER", actor: "reviewer", action: "APPROVE", source: null, details: "caseId=seed-new-001" },
];
