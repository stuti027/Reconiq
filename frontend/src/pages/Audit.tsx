// Page 5: Audit Trail (part 7.3.1, wireframe 06). Admin only. Data: contract 2.10 / section 4.

import { useCallback, useEffect, useState } from "react";

import { useAuth } from "../auth/AuthContext";
import { EmptyState } from "../components/EmptyState";
import { KpiTile } from "../components/KpiTile";
import {
  AUDIT_SOURCE,
  fetchAuditPage,
  fetchAuditSummary,
  NO_AUDIT_FILTERS,
  runAuditVerify,
  type AuditFilters,
  type AuditPage,
  type AuditRecord,
  type AuditSummary,
  type AuditVerifyResult,
} from "../contract/audit";
import { formatCount, formatIstDateTime, formatIstTime, istDayEnd, istDayStart } from "../contract/display";
import "./Audit.css";

const PAGE_SIZE = 25;

/** Loads whenever its inputs change; ignores answers that arrive after newer requests. */
function useLoad<T>(load: () => Promise<T>, deps: unknown[]) {
  const [data, setData] = useState<T | null>(null);
  const [error, setError] = useState<string | null>(null);
  useEffect(() => {
    let current = true;
    load()
      .then((d) => {
        if (current) {
          setData(d);
          setError(null);
        }
      })
      .catch((e: unknown) => {
        if (current) setError(e instanceof Error ? e.message : "Request failed");
      });
    return () => {
      current = false;
    };
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, deps);
  return { data, error };
}

/**
 * What one row's "Hash + signature" cell can honestly say. governance-service checks records in ascending id order
 * and reports only the first failure, so: below it -> valid, at it -> FAILED, above it -> not known.
 */
function integrityOf(record: AuditRecord, result: AuditVerifyResult | null): { text: string; className: string } {
  if (!result) return { text: "-", className: "au-muted" };
  if (result.passed) return { text: "valid", className: "au-valid" };
  if (result.firstFailedId == null) return { text: "unknown", className: "au-muted" };
  if (record.id < result.firstFailedId) return { text: "valid", className: "au-valid" };
  if (record.id === result.firstFailedId) return { text: "FAILED", className: "au-failed" };
  return { text: "not checked after the failure", className: "au-muted" };
}

/** The failed check in words: which record, or what is wrong with the trail as a whole. */
function failureText(result: AuditVerifyResult): string {
  const { problem, firstFailedId } = result;
  const checked = `(${formatCount(result.checked)} checked)`;
  if (problem === "HISTORY_ROLLED_BACK") return `The audit database was emptied or restored to an older copy ${checked}`;
  if (problem === "CHECKPOINT_NOT_CONFIGURED") {
    return `Not confirmed: no checkpoint is set up, so a deleted or restored trail would go unnoticed ${checked}`;
  }
  if (problem === "CHECKPOINT_MISSING" || problem === "CHECKPOINT_INVALID" || problem === "CHECKPOINT_UNAVAILABLE") {
    return `Not confirmed: the checkpoint outside the database is missing, altered or unreadable ${checked}`;
  }
  if (firstFailedId == null) {
    return problem === "RECORDS_MISSING"
      ? `The newest records are missing ${checked}`
      : `The signed end of the trail is missing or altered ${checked}`;
  }
  if (problem === "RECORDS_MISSING") return `Records are missing before #${firstFailedId} ${checked}`;
  if (problem === "ORDER_CHANGED") return `Records are out of order from #${firstFailedId} ${checked}`;
  return `First failing record: #${firstFailedId} ${checked}`;
}

function Filters({ filters, onChange }: { filters: AuditFilters; onChange: (f: AuditFilters) => void }) {
  const [fromDay, setFromDay] = useState("");
  const [toDay, setToDay] = useState("");
  const dateError = fromDay && toDay && fromDay > toDay ? "The start date is after the end date" : null;

  // IST days -> UTC instants; the end day is included, so "to" is the midnight after it.
  const applyDates = (nextFrom: string, nextTo: string) => {
    setFromDay(nextFrom);
    setToDay(nextTo);
    if (nextFrom && nextTo && nextFrom > nextTo) return;
    onChange({ ...filters, from: nextFrom ? istDayStart(nextFrom) : "", to: nextTo ? istDayEnd(nextTo) : "" });
  };

  return (
    <div className="filter-bar">
      <label>
        From
        <input type="date" value={fromDay} onChange={(e) => applyDates(e.target.value, toDay)} />
      </label>
      <label>
        To
        <input type="date" value={toDay} onChange={(e) => applyDates(fromDay, e.target.value)} />
      </label>
      <label>
        Event type
        <select value={filters.eventType} onChange={(e) => onChange({ ...filters, eventType: e.target.value })}>
          <option value="">All</option>
          <option value="USER">USER</option>
          <option value="SYSTEM">SYSTEM</option>
        </select>
      </label>
      <label>
        Actor
        <input
          value={filters.actor}
          placeholder="All (exact name)"
          onChange={(e) => onChange({ ...filters, actor: e.target.value.trim() })}
        />
      </label>
      <label>
        Source
        <input
          value={filters.source}
          placeholder="All (exact name)"
          onChange={(e) => onChange({ ...filters, source: e.target.value.trim() })}
        />
      </label>
      {dateError && <p className="au-error">{dateError}</p>}
    </div>
  );
}

function AuditBody() {
  const [filters, setFilters] = useState<AuditFilters>(NO_AUDIT_FILTERS);
  const [page, setPage] = useState(0);
  const [tick, setTick] = useState(0); // Refresh
  const [loadedAt, setLoadedAt] = useState<string | null>(null);
  const [verify, setVerify] = useState<AuditVerifyResult | null>(null);
  const [verifying, setVerifying] = useState(false);
  const [verifyError, setVerifyError] = useState<string | null>(null);

  const summary = useLoad<AuditSummary>(() => fetchAuditSummary(), [tick]);
  const records = useLoad<AuditPage>(
    () => fetchAuditPage(filters, page, PAGE_SIZE).finally(() => setLoadedAt(new Date().toISOString())),
    [filters, page, tick],
  );

  const changeFilters = useCallback((next: AuditFilters) => {
    setFilters(next);
    setPage(0);
  }, []);

  const runCheck = () => {
    setVerifying(true);
    setVerifyError(null);
    runAuditVerify()
      .then(setVerify)
      .catch((e: unknown) => setVerifyError(e instanceof Error ? e.message : "Request failed"))
      .finally(() => setVerifying(false));
  };

  const s = summary.data;
  const r = records.data;
  const integrityValue = verify ? (verify.passed ? `PASS (${formatCount(verify.checked)}/${formatCount(verify.checked)})` : "FAIL") : "Not run";
  const integritySubtitle = verifyError
    ? verifyError
    : verify
      ? verify.passed
        ? "Every record verified, and none are missing"
        : failureText(verify)
      : "Press \"Run integrity check\"";

  return (
    <div className="au-page">
      <div className="page-header">
        <h1>Audit trail</h1>
        <div className="header-actions">
          <button type="button" className="button primary" onClick={() => setTick((t) => t + 1)}>
            Refresh
          </button>
          {loadedAt && <span className="au-muted">Updated {formatIstTime(loadedAt)} IST</span>}
        </div>
      </div>

      {AUDIT_SOURCE === "mock" && (
        <p className="notice">
          Mock data in governance-service&apos;s exact format. The real records need a signed-in admin (login, part
          7.10); then build with <code>VITE_AUDIT_SOURCE=api</code>.
        </p>
      )}

      {summary.error && <EmptyState title="Can't load the audit summary" message={summary.error} />}

      <section className="kpi-strip" aria-label="Key numbers">
        <KpiTile title="Audit records" value={s ? formatCount(s.total) : "..."} subtitle="all records" />
        <div className={verify ? (verify.passed ? "au-kpi-pass" : "au-kpi-fail") : undefined}>
          <KpiTile title="Integrity check" value={integrityValue} subtitle={integritySubtitle} />
        </div>
        <KpiTile
          title="Approvals / rejections"
          value={s ? `${formatCount(s.approvals)} / ${formatCount(s.rejections)}` : "..."}
          subtitle={s && s.countedRecords < s.total ? `newest ${formatCount(s.countedRecords)} records` : "all records"}
        />
        <KpiTile
          title="Last record"
          value={s ? (s.lastOccurredAt ? `${formatIstTime(s.lastOccurredAt)} IST` : "None yet") : "..."}
          subtitle={s?.lastOccurredAt ? formatIstDateTime(s.lastOccurredAt) : undefined}
        />
      </section>

      <section className="au-bar">
        <Filters filters={filters} onChange={changeFilters} />
        <button type="button" className="button primary" onClick={runCheck} disabled={verifying}>
          {verifying ? "Checking..." : "Run integrity check"}
        </button>
      </section>

      <section className="chart-card">
        <div className="au-records-header">
          <h3>Records</h3>
          <span className="au-muted">
            newest first{r ? `, ${formatCount(r.total)} matching` : ""}
          </span>
        </div>
        {records.error && <EmptyState title="Can't load the records" message={records.error} />}
        {r && r.items.length === 0 && <EmptyState title="No records" message="Nothing matches these filters." />}
        {r && r.items.length > 0 && (
          <div className="data-table-wrapper">
            <table className="data-table au-table">
              <thead>
                <tr>
                  <th>Time (IST)</th>
                  <th>Event type</th>
                  <th>Actor</th>
                  <th>Action</th>
                  <th>Source</th>
                  <th>Details</th>
                  <th>Hash + signature</th>
                </tr>
              </thead>
              <tbody>
                {r.items.map((record) => {
                  const integrity = integrityOf(record, verify);
                  return (
                    <tr key={record.id} className={integrity.text === "FAILED" ? "au-row-failed" : undefined}>
                      <td>{formatIstDateTime(record.occurredAt)}</td>
                      <td>{record.eventType}</td>
                      <td>{record.actor ?? "-"}</td>
                      <td>{record.action}</td>
                      <td>{record.source ?? "-"}</td>
                      <td>{record.details ?? "-"}</td>
                      <td className={integrity.className}>{integrity.text}</td>
                    </tr>
                  );
                })}
              </tbody>
            </table>
          </div>
        )}
        {r && r.totalPages > 1 && (
          <div className="pager">
            <button type="button" className="button ghost" disabled={page === 0} onClick={() => setPage(page - 1)}>
              Previous
            </button>
            <span>
              Page {formatCount(page + 1)} of {formatCount(r.totalPages)}
            </span>
            <button type="button" className="button ghost" disabled={page + 1 >= r.totalPages} onClick={() => setPage(page + 1)}>
              Next
            </button>
          </div>
        )}
        <p className="au-note">
          The check runs in the governance service: it recomputes each record&apos;s hash and verifies its signature,
          in id order, and reports the first record that fails. The page only shows the result.
        </p>
      </section>
    </div>
  );
}

export default function Audit() {
  const { role } = useAuth();
  // The menu already hides this page from other roles; this also covers someone typing /audit directly.
  if (role !== "ADMIN") {
    return (
      <div className="au-page">
        <h1>Audit trail</h1>
        <EmptyState title="Admin only" message="The audit trail is visible to the Admin role only." />
      </div>
    );
  }
  return <AuditBody />;
}
