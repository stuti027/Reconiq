// Page 4: Review Queue (part 7.5.2). Data: contract 3.5-3.7.
// Wireframe 05 is not stored in this repository. The layout follows the dashboard pages and that feature list.

import { useEffect, useState } from "react";

import { useAuth } from "../auth/AuthContext";
import { ApiError } from "../lib/api";
import { DataTable } from "../components/DataTable";
import { EmptyState } from "../components/EmptyState";
import { KpiTile } from "../components/KpiTile";
import { StatusText } from "../components/StatusText";
import { formatAge, formatCount, formatIstDateTime, formatMoney } from "../contract/display";
import {
  AUTO_RESOLVE_LIMITS,
  approveReview,
  fetchReviewHistory,
  fetchReviewQueue,
  kpisFromQueue,
  rejectReview,
  reopenReview,
  REVIEW_ACTIONS,
  REVIEW_SOURCE,
  type ReviewAction,
  type ReviewCase,
  type ReviewHistory,
  fetchReviewCounts,
  type ReviewCounts,
  type ReviewKpis,
  type ReviewQueue,
} from "../contract/review";
import { outcomeFromHistory, type ReviewOutcome } from "../contract/reviewOutcome";
import { reasonText } from "../contract/reasons";
import { decisionError, type ReviewDecision } from "../contract/reviewValidation";
import { isUnavailable, type Maybe } from "../contract/types";
import "./Review.css";

const PAGE_SIZE = 25;
// Often enough that a case another reviewer decides stops offering its buttons.
const REFRESH_MS = 15000;
const OUTCOME_TITLE = { approve: "Approved", reject: "Rejected", reopen: "Reopened" } as const;
const NOT_AVAILABLE = "Not available yet";

function errorMessage(err: unknown): string {
  return err instanceof Error ? err.message : "Request failed";
}

function unavailableCopy(reason: string): string {
  const text = reasonText(reason);
  if (!text || text === reason) return reason;
  return `${text} (${reason})`;
}

function tile(value: Maybe<number> | undefined, format: (n: number) => string) {
  if (value === undefined) return { value: "...", subtitle: undefined as string | undefined };
  if (isUnavailable(value)) return { value: NOT_AVAILABLE, subtitle: unavailableCopy(value.reason) };
  return { value: format(value), subtitle: undefined as string | undefined };
}

function moneyText(item: ReviewCase): string {
  const raw = item.discrepancy?.value ?? (item.discrepancyAmount != null ? String(item.discrepancyAmount) : null);
  if (raw == null || raw === "") return "—";
  const currency = item.discrepancy?.currency || item.currency;
  return currency ? formatMoney(raw, currency) : raw;
}

function ReviewBody() {
  const { username, role } = useAuth();
  const canAct = role === "REVIEWER";
  const [page, setPage] = useState(0);
  const [tick, setTick] = useState(0);
  const [queue, setQueue] = useState<ReviewQueue | { available: false; reason: string } | null>(null);
  const [counts, setCounts] = useState<ReviewCounts | null>(null);
  const [queueError, setQueueError] = useState<string | null>(null);
  const [queueLoading, setQueueLoading] = useState(true);
  const [selectedId, setSelectedId] = useState<string | null>(null);
  const [pinned, setPinned] = useState<ReviewCase | null>(null);
  const [history, setHistory] = useState<ReviewHistory | null>(null);
  const [historyError, setHistoryError] = useState<string | null>(null);
  const [historyLoading, setHistoryLoading] = useState(false);
  const [action, setAction] = useState<ReviewAction | "">("");
  const [notes, setNotes] = useState("");
  const [submitting, setSubmitting] = useState<ReviewDecision | null>(null);
  const [outcome, setOutcome] = useState<ReviewOutcome | null>(null);
  const [formError, setFormError] = useState<string | null>(null);
  const [success, setSuccess] = useState<string | null>(null);

  useEffect(() => {
    const timer = window.setInterval(() => setTick((value) => value + 1), REFRESH_MS);
    return () => window.clearInterval(timer);
  }, []);

  useEffect(() => {
    let active = true;
    fetchReviewQueue(page, PAGE_SIZE)
      .then((body) => {
        if (!active) return;
        setQueue(body);
        setQueueError(null);
      })
      .catch((err: unknown) => {
        if (!active) return;
        setQueue(null);
        setQueueError(errorMessage(err));
      })
      .finally(() => {
        if (active) setQueueLoading(false);
      });
    return () => {
      active = false;
    };
  }, [page, tick]);

  useEffect(() => {
    let active = true;
    fetchReviewCounts()
      .then((body) => active && setCounts(body))
      .catch(() => active && setCounts(null));
    return () => {
      active = false;
    };
  }, [tick]);

  useEffect(() => {
    if (!selectedId) return;
    let active = true;
    fetchReviewHistory(selectedId)
      .then((body) => {
        if (active) setHistory(body);
      })
      .catch((err: unknown) => {
        if (!active) return;
        setHistory(null);
        setHistoryError(errorMessage(err));
      })
      .finally(() => {
        if (active) setHistoryLoading(false);
      });
    return () => {
      active = false;
    };
  }, [selectedId, tick]);

  const kpis: ReviewKpis | null = kpisFromQueue(queue, counts);
  const unavailableQueue = queue != null && isUnavailable(queue);
  const items = queue && !isUnavailable(queue) ? queue.items : [];
  const live = items.find((item) => item.caseId === selectedId) ?? null;
  const selected = live ?? (pinned?.caseId === selectedId ? pinned : null);
  // What this reviewer just did shows at once; a decision by someone else shows after the next refresh.
  const decided = outcome ?? outcomeFromHistory(history);
  const canDecide = canAct && !submitting && live != null;
  const totalPages = queue && !isUnavailable(queue) && queue.size > 0 ? Math.ceil(queue.total / queue.size) : 0;

  function selectCase(item: ReviewCase) {
    setSelectedId(item.caseId);
    setPinned(item);
    setHistory(null);
    setHistoryError(null);
    setHistoryLoading(true);
    setAction("");
    setNotes("");
    setFormError(null);
    setSuccess(null);
    setOutcome(null);
  }

  async function run(kind: ReviewDecision) {
    if (!selected || submitting || !canAct) return;
    const invalid = decisionError(kind, action, notes);
    if (invalid) {
      setFormError(invalid);
      setSuccess(null);
      return;
    }
    setSubmitting(kind);
    setFormError(null);
    setSuccess(null);
    setQueueLoading(true);
    if (selectedId) setHistoryLoading(true);
    try {
      if (kind === "approve") {
        await approveReview(selected.caseId, { action: action as ReviewAction, notes: notes.trim() }, username);
      } else if (kind === "reject") {
        await rejectReview(selected.caseId, { notes: notes.trim(), closeImmediately: false }, username);
      } else {
        await reopenReview(selected.caseId, { reason: notes.trim() }, username);
      }
      setOutcome({
        kind,
        actor: username,
        at: new Date().toISOString(),
        action: kind === "approve" ? action : null,
        notes: notes.trim(),
      });
      setNotes("");
      setSuccess(
        kind === "approve" ? "Case approved." : kind === "reject" ? "Case rejected." : "Case reopened.",
      );
      setTick((value) => value + 1);
    } catch (err: unknown) {
      setFormError(errorMessage(err));
      setQueueLoading(false);
      setHistoryLoading(false);
      // Someone else was faster: load their decision, which then replaces the buttons.
      if (err instanceof ApiError && err.status === 409) setTick((value) => value + 1);
    } finally {
      setSubmitting(null);
    }
  }

  const waiting = tile(kpis?.waiting, formatCount);
  const oldest = tile(kpis?.oldestWaitingSeconds, formatAge);
  const autoResolved = tile(kpis?.autoResolved, formatCount);
  const decidedTile =
    kpis && isUnavailable(kpis.approved)
      ? { value: NOT_AVAILABLE, subtitle: unavailableCopy(kpis.approved.reason) }
      : kpis && !isUnavailable(kpis.approved) && !isUnavailable(kpis.rejected)
        ? { value: `${formatCount(kpis.approved)} / ${formatCount(kpis.rejected)}`, subtitle: "approved / rejected" }
        : { value: "...", subtitle: undefined as string | undefined };

  return (
    <div>
      <header className="page-header">
        <div>
          <h1>Review queue</h1>
          <p>Cases waiting for a reviewer, oldest first.</p>
        </div>
        <button
          type="button"
          className="button primary"
          onClick={() => {
            setQueueLoading(true);
            setTick((value) => value + 1);
          }}
        >
          Refresh
        </button>
      </header>

      {REVIEW_SOURCE === "mock" && (
        <p className="notice">
          Mock review cases in the 7.5.1 response shape. Live Phase 5 data needs{" "}
          <code>VITE_REVIEW_SOURCE=api</code>.
        </p>
      )}

      <section className="kpi-strip" aria-label="Review totals">
        <KpiTile title="Waiting" value={queueLoading && !kpis ? "..." : waiting.value} subtitle={waiting.subtitle} />
        <KpiTile title="Oldest waiting" value={queueLoading && !kpis ? "..." : oldest.value} subtitle={oldest.subtitle} />
        <KpiTile title="Auto-resolved" value={queueLoading && !kpis ? "..." : autoResolved.value} subtitle={autoResolved.subtitle} />
        <KpiTile title="Approved / Rejected" value={queueLoading && !kpis ? "..." : decidedTile.value} subtitle={decidedTile.subtitle} />
      </section>

      <section className="rv-limits" aria-label="Auto-resolve limits">
        <h2>Auto-resolve limits</h2>
        <dl>
          <div>
            <dt>Amount</dt>
            <dd>{AUTO_RESOLVE_LIMITS.amount}</dd>
          </div>
          <div>
            <dt>Confidence</dt>
            <dd>{AUTO_RESOLVE_LIMITS.confidence}</dd>
          </div>
        </dl>
      </section>

      {success && <p className="notice rv-success">{success}</p>}
      {queueError && <EmptyState title="Can't load the review queue" message={queueError} />}
      {unavailableQueue && (
        <EmptyState title="Review queue unavailable" message={unavailableCopy(queue.reason)} />
      )}

      {!unavailableQueue && <div className="rv-layout">
        <section className="rv-panel" aria-label="Pending cases">
          <h2>Pending cases</h2>
          {queueLoading && <p className="rv-muted">Loading cases…</p>}
          {!queueLoading && !unavailableQueue && !queueError && items.length === 0 && (
            <EmptyState title="No cases waiting" message="There are no pending review cases." />
          )}
          {items.length > 0 && (
            <>
              <DataTable headers={["Case", "Discrepancy", "Reason", "Waiting", ""]}>
                {items.map((item) => (
                  <tr key={item.caseId} className={item.caseId === selectedId ? "rv-selected" : undefined}>
                    <td>{item.caseId}</td>
                    <td>{moneyText(item)}</td>
                    <td>{item.reason || "—"}</td>
                    <td>{item.waitingSeconds == null ? "—" : formatAge(item.waitingSeconds)}</td>
                    <td>
                      <button type="button" className="link-button" onClick={() => selectCase(item)}>
                        Open
                      </button>
                    </td>
                  </tr>
                ))}
              </DataTable>
              {totalPages > 1 && (
                <div className="pager">
                  <span>
                    Page {formatCount(page + 1)} of {formatCount(totalPages)}
                  </span>
                  <div>
                    <button
                      type="button"
                      className="button ghost"
                      disabled={page === 0}
                      onClick={() => {
                        setQueueLoading(true);
                        setPage(page - 1);
                      }}
                    >
                      Previous
                    </button>
                    <button
                      type="button"
                      className="button ghost"
                      disabled={page + 1 >= totalPages}
                      onClick={() => {
                        setQueueLoading(true);
                        setPage(page + 1);
                      }}
                    >
                      Next
                    </button>
                  </div>
                </div>
              )}
            </>
          )}
        </section>

        <section className="rv-panel" aria-label="Case details">
          <h2>Case details</h2>
          {!selected && <p className="rv-muted">Select a case to see its details, evidence and history.</p>}
          {selected && (
            <>
              {!live && !decided && <p className="rv-muted">This case is no longer in the waiting queue.</p>}
              <dl className="detail-list">
                <div>
                  <dt>Case</dt>
                  <dd>{selected.caseId}</dd>
                </div>
                <div>
                  <dt>State</dt>
                  <dd>{(outcome ? OUTCOME_TITLE[outcome.kind] : history?.snapshot?.state) || selected.state || "—"}</dd>
                </div>
                <div>
                  <dt>Discrepancy</dt>
                  <dd>{moneyText(selected)}</dd>
                </div>
                <div>
                  <dt>Reason</dt>
                  <dd>{selected.reason || "—"}</dd>
                </div>
                <div>
                  <dt>Waiting</dt>
                  <dd>{decided || selected.waitingSeconds == null ? "—" : formatAge(selected.waitingSeconds)}</dd>
                </div>
                <div>
                  <dt>Root cause</dt>
                  <dd>{selected.rootCause || "—"}</dd>
                </div>
              </dl>

              <h3>Evidence</h3>
              {!selected.citedEvidence || selected.citedEvidence.length === 0 ? (
                <p className="rv-muted">No cited evidence was returned for this case.</p>
              ) : (
                <ul className="plain-list">
                  {selected.citedEvidence.map((item) => (
                    <li key={`${item.kind}-${item.refId}`}>
                      {item.kind} · {item.refId}
                    </li>
                  ))}
                </ul>
              )}

              <h3>Decision</h3>
              {decided && (
                <div className={`rv-outcome rv-outcome-${decided.kind}`} role="status">
                  <strong>{OUTCOME_TITLE[decided.kind]}</strong>
                  <span>
                    by {decided.actor || "unknown reviewer"}
                    {decided.at ? ` · ${formatIstDateTime(decided.at)}` : ""}
                  </span>
                  {decided.action && <span>Action: {decided.action}</span>}
                  {decided.notes && <span>Notes: {decided.notes}</span>}
                  {decided.kind === "approve" && <span>This decision is final.</span>}
                  {decided.kind === "reopen" && <span>The case has gone back to investigation.</span>}
                </div>
              )}
              {!canAct && !decided && (
                <p className="rv-muted">Only a reviewer can approve or reject a case.</p>
              )}
              {/* Phase 5 reopens rejected cases only, so Reopen is offered there and nowhere else. */}
              {(!decided || (canAct && decided.kind === "reject")) && (
                <form
                  className="rv-actions"
                  onSubmit={(event) => {
                    event.preventDefault();
                  }}
                >
                  {!decided && (
                    <label>
                      Action
                      <select
                        value={action}
                        disabled={!canDecide}
                        onChange={(event) => setAction(event.target.value as ReviewAction | "")}
                      >
                        <option value="">Choose an action</option>
                        {REVIEW_ACTIONS.map((value) => (
                          <option key={value} value={value}>
                            {value}
                          </option>
                        ))}
                      </select>
                    </label>
                  )}
                  <label>
                    {decided ? "Reason for reopening (required)" : "Notes (required)"}
                    <textarea
                      rows={decided ? 2 : 4}
                      value={notes}
                      disabled={decided ? submitting != null : !canDecide}
                      onChange={(event) => setNotes(event.target.value)}
                      required
                      placeholder={decided ? "Required to reopen" : "Required to approve or reject"}
                    />
                  </label>
                  {formError && (
                    <p className="form-error" role="alert">
                      {formError}
                    </p>
                  )}
                  <div className="rv-buttons">
                    {decided ? (
                      <button type="button" className="button ghost" disabled={submitting != null} onClick={() => void run("reopen")}>
                        {submitting === "reopen" ? "Reopening…" : "Reopen"}
                      </button>
                    ) : (
                      <>
                        <button type="button" className="button primary" disabled={!canDecide} onClick={() => void run("approve")}>
                          {submitting === "approve" ? "Approving…" : "Approve"}
                        </button>
                        <button type="button" className="button rv-danger" disabled={!canDecide} onClick={() => void run("reject")}>
                          {submitting === "reject" ? "Rejecting…" : "Reject"}
                        </button>
                      </>
                    )}
                  </div>
                </form>
              )}

              <h3>History</h3>
              {historyLoading && <p className="rv-muted">Loading history…</p>}
              {historyError && (
                <p className="form-error" role="alert">
                  {historyError}
                </p>
              )}
              {history && (history.auditEntries == null || history.auditEntries.length === 0) && !historyLoading && (
                <p className="rv-muted">No review history for this case yet.</p>
              )}
              {history?.auditEntries && history.auditEntries.length > 0 && (
                <ul className="plain-list">
                  {history.auditEntries.map((entry, index) => (
                    <li key={`${entry.transitionedAt ?? "time"}-${index}`}>
                      <StatusText status="info">{entry.action || entry.toState || "Update"}</StatusText>{" "}
                      {entry.actor || "Unknown reviewer"}
                      {entry.transitionedAt ? ` · ${formatIstDateTime(entry.transitionedAt)}` : ""}
                      {entry.reason ? ` · ${entry.reason}` : ""}
                    </li>
                  ))}
                </ul>
              )}
            </>
          )}
        </section>
      </div>}
    </div>
  );
}

export default function Review() {
  const { role } = useAuth();
  if (role !== "REVIEWER" && role !== "ADMIN") {
    return (
      <div>
        <h1>Review queue</h1>
        <EmptyState title="Reviewers and admins only" message="The review queue is not available to the Viewer role." />
      </div>
    );
  }
  return <ReviewBody />;
}
