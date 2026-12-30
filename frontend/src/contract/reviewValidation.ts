// What Phase 5 requires before it accepts a decision. Checked here first, so the reviewer sees it on the form.
// Phase 5 refuses a blank note for all three decisions, and an approval without an action.

export type ReviewDecision = "approve" | "reject" | "reopen";

const DONE: Record<ReviewDecision, string> = { approve: "approved", reject: "rejected", reopen: "reopened" };

/** The message to show, or null when the decision can be sent. */
export function decisionError(decision: ReviewDecision, action: string, notes: string): string | null {
  if (decision === "approve" && action === "") return "Choose an action before approving.";
  if (notes.trim() === "") return `Notes are required before a case can be ${DONE[decision]}.`;
  return null;
}
