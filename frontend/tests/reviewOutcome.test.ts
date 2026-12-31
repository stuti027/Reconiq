import assert from "node:assert/strict";
import { test } from "node:test";

import { outcomeFromHistory } from "../src/contract/reviewOutcome.ts";

const approved = { toState: "APPROVED", action: "FEE_WRITE_OFF", actor: "reviewer", reason: "Fee", transitionedAt: "2026-12-31T03:04:24Z" };
const closed = { toState: "CLOSED", actor: "reviewer", reason: "Fee", transitionedAt: "2026-12-31T03:04:25Z" };
const rejected = { toState: "REJECTED", actor: "asha", reason: "Short", transitionedAt: "2026-12-30T08:00:00Z" };

test("a waiting case has no outcome, even when it was rejected and reopened before", () => {
  assert.equal(outcomeFromHistory(null), null);
  assert.equal(outcomeFromHistory({ snapshot: { state: "PENDING_REVIEW" }, auditEntries: [rejected] }), null);
});

test("a closed case shows the approval, not the closing step", () => {
  const outcome = outcomeFromHistory({ snapshot: { state: "CLOSED" }, auditEntries: [closed, approved] });
  assert.deepEqual(outcome, { kind: "approve", actor: "reviewer", at: approved.transitionedAt, action: "FEE_WRITE_OFF", notes: "Fee" });
});

test("the latest decision wins, whatever the order", () => {
  assert.equal(outcomeFromHistory({ snapshot: { state: "CLOSED" }, auditEntries: [approved, rejected] })?.kind, "approve");
  assert.equal(outcomeFromHistory({ snapshot: { state: "REJECTED" }, auditEntries: [rejected] })?.kind, "reject");
});

test("a case closed automatically has no reviewer decision", () => {
  assert.equal(outcomeFromHistory({ snapshot: { state: "CLOSED" }, auditEntries: [{ toState: "AUTO_RESOLVED" }, closed] }), null);
});
