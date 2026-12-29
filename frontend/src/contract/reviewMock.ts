// Local Review Queue data for VITE_REVIEW_SOURCE other than "api".
// Shapes match contract 3.5-3.7 and Phase 5 history. Actions update this store so the page can be exercised
// without Phase 5.

import type { ReviewCase, ReviewHistory, ReviewHistoryEntry, ReviewKpis } from "./review";

const CASES: ReviewCase[] = [
  {
    caseId: "int-001",
    state: "PENDING_REVIEW",
    discrepancy: { value: "12.50", currency: "INR" },
    reason: "Currency mismatch",
    waitingSeconds: 7200,
    rootCause: "Gateway fee deducted before settlement",
    citedEvidence: [{ kind: "transaction", refId: "evt_bank_fee_001" }],
  },
  {
    caseId: "int-002",
    state: "PENDING_REVIEW",
    discrepancy: { value: "40.00", currency: "INR" },
    reason: "Amount does not match the settlement",
    waitingSeconds: 3600,
    rootCause: "Settlement file omitted the fee line",
    citedEvidence: [{ kind: "transaction", refId: "evt_bank_fee_002" }],
  },
  {
    caseId: "int-003",
    state: "PENDING_REVIEW",
    discrepancy: null,
    reason: null,
    waitingSeconds: null,
    rootCause: null,
    citedEvidence: null,
  },
  {
    caseId: "seed-split-001",
    state: "PENDING_REVIEW",
    discrepancy: { value: "100.00", currency: "USD" },
    reason: "Split payment needs a manual check",
    waitingSeconds: 5400,
    rootCause: "Two gateway captures share one bank credit",
    citedEvidence: [
      { kind: "transaction", refId: "evt_gw_split_001" },
      { kind: "past_case", refId: "case-07" },
    ],
  },
];

const HISTORY: Record<string, ReviewHistoryEntry[]> = {
  "int-001": [
    {
      caseId: "int-001",
      fromState: "INVESTIGATING",
      toState: "PENDING_REVIEW",
      action: null,
      actor: "system",
      reason: "Sent for review",
      transitionedAt: "2026-12-14T08:00:00Z",
    },
  ],
  "int-002": [],
  "int-003": [],
  "seed-split-001": [],
};

const autoResolved = 4;
let approved = 2;
let rejected = 1;

function pending(): ReviewCase[] {
  return [...CASES].sort((a, b) => (b.waitingSeconds ?? -1) - (a.waitingSeconds ?? -1));
}

export function mockQueue(page: number, size: number) {
  const items = pending();
  const total = items.length;
  return {
    items: items.slice(page * size, page * size + size),
    page,
    size,
    total,
  };
}

export function mockKpis(): ReviewKpis {
  const items = pending();
  const withWait = items.filter((item) => item.waitingSeconds != null);
  return {
    waiting: items.length,
    oldestWaitingSeconds:
      withWait.length === 0
        ? { available: false, reason: "NO_DATA_YET" }
        : Math.max(...withWait.map((item) => item.waitingSeconds as number)),
    autoResolved,
    approved,
    rejected,
  };
}

export function mockHistory(caseId: string): ReviewHistory {
  return {
    snapshot: { caseId, state: CASES.some((item) => item.caseId === caseId) ? "PENDING_REVIEW" : "CLOSED" },
    auditEntries: HISTORY[caseId] ? [...HISTORY[caseId]] : [],
  };
}

function record(caseId: string, action: string, actor: string, reason: string | null, toState: string) {
  const entry: ReviewHistoryEntry = {
    caseId,
    fromState: "PENDING_REVIEW",
    toState,
    action,
    actor,
    reason,
    transitionedAt: new Date().toISOString(),
  };
  HISTORY[caseId] = [...(HISTORY[caseId] ?? []), entry];
}

const closed = new Map<string, ReviewCase>();

function take(caseId: string): ReviewCase | undefined {
  const index = CASES.findIndex((item) => item.caseId === caseId);
  if (index < 0) return undefined;
  const [item] = CASES.splice(index, 1);
  closed.set(caseId, item);
  return item;
}

export function mockApprove(caseId: string, action: string, notes: string | null, actor: string) {
  const item = take(caseId);
  if (!item) throw new Error("No review case for id: " + caseId);
  approved += 1;
  record(caseId, action, actor, notes, "CLOSED");
  return { caseId, state: "CLOSED" };
}

export function mockReject(caseId: string, notes: string, actor: string) {
  const item = take(caseId);
  if (!item) throw new Error("No review case for id: " + caseId);
  rejected += 1;
  record(caseId, "REJECT", actor, notes, "REJECTED");
  return { caseId, state: "REJECTED" };
}

export function mockReopen(caseId: string, reason: string | null, actor: string) {
  const existing = CASES.find((item) => item.caseId === caseId);
  if (!existing) {
    const prior = closed.get(caseId);
    CASES.push(
      prior
        ? { ...prior, state: "PENDING_REVIEW", waitingSeconds: 0 }
        : {
            caseId,
            state: "PENDING_REVIEW",
            discrepancy: null,
            reason,
            waitingSeconds: 0,
            rootCause: null,
            citedEvidence: null,
          },
    );
  }
  record(caseId, "REOPEN", actor, reason, "INVESTIGATING");
  return { caseId, state: "INVESTIGATING" };
}

