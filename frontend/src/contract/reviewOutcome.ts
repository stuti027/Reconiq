// The decision already taken on a case, so the page can show it in place of the decision buttons.

import type { ReviewHistory } from "./review";

export interface ReviewOutcome {
  kind: "approve" | "reject" | "reopen";
  actor: string | null;
  at: string | null;
  action: string | null;
  notes: string | null;
}

/** The latest approval or rejection, or null while the case is waiting or was never decided by a person. */
export function outcomeFromHistory(history: ReviewHistory | null): ReviewOutcome | null {
  const state = history?.snapshot?.state;
  if (state !== "APPROVED" && state !== "REJECTED" && state !== "CLOSED") return null;
  const decisions = (history?.auditEntries ?? []).filter(
    (entry) => entry.toState === "APPROVED" || entry.toState === "REJECTED",
  );
  if (decisions.length === 0) return null;
  const last = decisions.reduce((a, b) => ((b.transitionedAt ?? "") > (a.transitionedAt ?? "") ? b : a));
  return {
    kind: last.toState === "APPROVED" ? "approve" : "reject",
    actor: last.actor ?? null,
    at: last.transitionedAt ?? null,
    action: last.action ?? null,
    notes: last.reason ?? null,
  };
}
