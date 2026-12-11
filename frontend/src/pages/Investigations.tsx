import { useCallback, useEffect, useState, type FormEvent } from "react";
import { BackendStatus } from "../components/BackendStatus";
import { ChartCard } from "../components/ChartCard";
import { DataTable } from "../components/DataTable";
import { EmptyState } from "../components/EmptyState";
import { KpiTile } from "../components/KpiTile";
import { SidePanel } from "../components/SidePanel";
import { StatusText } from "../components/StatusText";
import { apiFetch } from "../lib/api";
import { formatDateTime, formatDuration } from "../lib/format";
import {
  countFor,
  formatLabel,
  isUnavailable,
  statusTone,
  sumCounts,
  unavailableMessage,
  type AnomaliesSummary,
  type CountGroup,
  type EvidenceView,
  type InvestigationDetail,
  type InvestigationPage,
  type InvestigationStats,
} from "../lib/investigations";
import { usePolling } from "../lib/usePolling";

const PAGE_SIZE = 10;

const STATUSES = [
  "RECEIVED",
  "IN_PROGRESS",
  "AWAITING_DELIVERY",
  "DELIVERED",
  "FAILED",
] as const;

const RESULTS = ["RESOLVED", "LOW_CONFIDENCE", "FAILED"] as const;
const SOURCE_PHASES = ["PHASE_3", "PHASE_6"] as const;

const TABLE_HEADERS = [
  "Case ID",
  "Source phase",
  "Status",
  "Result",
  "Attempts",
  "Received",
  "Finished",
  "Delivered",
];

function errorMessage(err: unknown): string {
  return err instanceof Error ? err.message : "Something went wrong";
}

function CountList({ groups, empty }: { groups: CountGroup[]; empty: string }) {
  if (groups.length === 0) {
    return <EmptyState title="Nothing to show" message={empty} />;
  }

  const largest = Math.max(...groups.map((group) => group.count), 1);

  return (
    <div>
      {groups.map((group) => (
        <div className="count-row" key={group.key}>
          <span>{formatLabel(group.key)}</span>
          <div className="count-bar" aria-hidden="true">
            <span style={{ width: `${(group.count / largest) * 100}%` }} />
          </div>
          <strong>{group.count}</strong>
        </div>
      ))}
    </div>
  );
}

export default function Investigations() {
  const [refreshToken, setRefreshToken] = useState(0);
  const [status, setStatus] = useState("");
  const [result, setResult] = useState("");
  const [sourcePhase, setSourcePhase] = useState("");
  const [page, setPage] = useState(0);
  const [caseQuery, setCaseQuery] = useState("");
  const [selectedCaseId, setSelectedCaseId] = useState<string | null>(null);

  const [list, setList] = useState<InvestigationPage | null>(null);
  const [listLoading, setListLoading] = useState(true);
  const [listError, setListError] = useState<string | null>(null);

  const [detail, setDetail] = useState<InvestigationDetail | null>(null);
  const [detailLoading, setDetailLoading] = useState(false);
  const [detailError, setDetailError] = useState<string | null>(null);

  const loadStats = useCallback(() => {
    void refreshToken;
    return apiFetch<InvestigationStats>("/api/reporting/investigations/stats");
  }, [refreshToken]);
  const loadAnomalies = useCallback(() => {
    void refreshToken;
    return apiFetch<AnomaliesSummary>("/api/reporting/anomalies/summary");
  }, [refreshToken]);

  const statsState = usePolling(loadStats, 30000);
  const anomaliesState = usePolling(loadAnomalies, 30000);

  useEffect(() => {
    const params = new URLSearchParams();
    if (status) params.set("status", status);
    if (result) params.set("result", result);
    if (sourcePhase) params.set("sourcePhase", sourcePhase);
    params.set("page", String(page));
    params.set("size", String(PAGE_SIZE));

    let active = true;

    apiFetch<InvestigationPage>(`/api/reporting/investigations?${params.toString()}`)
      .then((body) => {
        if (!active) return;
        setList(body);
        setListError(null);
      })
      .catch((err: unknown) => {
        if (!active) return;
        setList(null);
        setListError(errorMessage(err));
      })
      .finally(() => {
        if (active) setListLoading(false);
      });

    return () => {
      active = false;
    };
  }, [status, result, sourcePhase, page, refreshToken]);

  useEffect(() => {
    if (!selectedCaseId) {
      return;
    }

    let active = true;

    apiFetch<InvestigationDetail>(
      `/api/reporting/investigations/${encodeURIComponent(selectedCaseId)}`
    )
      .then((body) => {
        if (!active) return;
        setDetail(body);
      })
      .catch((err: unknown) => {
        if (!active) return;
        setDetail(null);
        setDetailError(errorMessage(err));
      })
      .finally(() => {
        if (active) setDetailLoading(false);
      });

    return () => {
      active = false;
    };
  }, [selectedCaseId, refreshToken]);

  function openCase(caseId: string) {
    setSelectedCaseId(caseId);
    setDetail(null);
    setDetailError(null);
    setDetailLoading(true);
  }

  function closeCase() {
    setSelectedCaseId(null);
    setDetail(null);
    setDetailError(null);
    setDetailLoading(false);
  }

  function changeFilter(next: "status" | "result" | "sourcePhase", value: string) {
    if (next === "status") setStatus(value);
    if (next === "result") setResult(value);
    if (next === "sourcePhase") setSourcePhase(value);
    setPage(0);
    setListLoading(true);
  }

  function clearFilters() {
    setStatus("");
    setResult("");
    setSourcePhase("");
    setCaseQuery("");
    setPage(0);
    setListLoading(true);
  }

  function findCase(event: FormEvent) {
    event.preventDefault();
    const caseId = caseQuery.trim();
    if (!caseId) return;
    openCase(caseId);
  }

  function refresh() {
    setListLoading(true);
    if (selectedCaseId) setDetailLoading(true);
    setRefreshToken((value) => value + 1);
  }

  const stats = statsState.data;
  const anomalies = anomaliesState.data;
  const totalPages =
    list && list.size > 0 ? Math.ceil(list.total / list.size) : 0;
  const rangeStart = list && list.total > 0 ? list.page * list.size + 1 : 0;
  const rangeEnd = list ? Math.min(list.total, (list.page + 1) * list.size) : 0;
  const endToEnd = stats?.endToEnd;
  const anomalyValue = anomalies?.anomalies;

  return (
    <div className="investigations-page">
      <header className="page-header">
        <div>
          <h1>Investigations and Anomalies</h1>
          <p>
            Review investigation cases, stage and result counts, and whether
            anomaly data is available.
          </p>
        </div>
        <button
          type="button"
          className="button primary"
          onClick={refresh}
        >
          Refresh
        </button>
      </header>

      <section className="page-section" aria-labelledby="stats-heading">
        <h2 id="stats-heading">Statistics</h2>
        {statsState.error && (
          <p className="form-error" role="alert">
            {statsState.error}
          </p>
        )}
        {statsState.loading && !stats && <p>Loading statistics…</p>}
        {stats && (
          <>
            <div className="dashboard-grid">
              <KpiTile
                title="Investigation cases"
                value={sumCounts(stats.byStage)}
                subtitle="Sum of cases by stage"
              />
              <KpiTile
                title="Past cases stored"
                value={stats.pastCasesStored}
                subtitle="Saved after a resolved investigation"
              />
              <KpiTile
                title="Failed results"
                value={countFor(stats.byResult, "FAILED")}
                subtitle="Result status Failed"
              />
              {endToEnd && isUnavailable(endToEnd) ? (
                <KpiTile
                  title="End-to-end time"
                  value="Unavailable"
                  subtitle={unavailableMessage(endToEnd.reason)}
                />
              ) : endToEnd ? (
                <KpiTile
                  title="Median duration"
                  value={formatDuration(endToEnd.medianSeconds)}
                  subtitle={`Longest ${formatDuration(endToEnd.maxSeconds)}`}
                />
              ) : null}
              <BackendStatus />
            </div>

            <div className="section-grid">
              <ChartCard title="Cases by stage" subtitle="Current case status">
                <CountList
                  groups={stats.byStage}
                  empty="No investigation cases are stored yet."
                />
              </ChartCard>
              <ChartCard title="Results" subtitle="Outcome recorded on the case">
                <CountList
                  groups={stats.byResult}
                  empty="No investigation has a result yet."
                />
              </ChartCard>
              <ChartCard
                title="Failures by reason"
                subtitle="Present only when a result and failure reason were stored"
              >
                <CountList
                  groups={stats.failuresByReason}
                  empty="No failure reasons are stored."
                />
              </ChartCard>
            </div>
          </>
        )}
      </section>

      <section className="page-section" aria-labelledby="cases-heading">
        <h2 id="cases-heading">Investigation cases</h2>
        <form className="filter-bar" onSubmit={findCase}>
          <label>
            Case ID
            <input
              value={caseQuery}
              onChange={(event) => setCaseQuery(event.target.value)}
              placeholder="Exact case id"
              aria-label="Case ID"
            />
          </label>
          <label>
            Status
            <select
              value={status}
              aria-label="Status"
              onChange={(event) => changeFilter("status", event.target.value)}
            >
              <option value="">All statuses</option>
              {STATUSES.map((value) => (
                <option key={value} value={value}>
                  {formatLabel(value)}
                </option>
              ))}
            </select>
          </label>
          <label>
            Result
            <select
              value={result}
              aria-label="Result"
              onChange={(event) => changeFilter("result", event.target.value)}
            >
              <option value="">All results</option>
              {RESULTS.map((value) => (
                <option key={value} value={value}>
                  {formatLabel(value)}
                </option>
              ))}
            </select>
          </label>
          <label>
            Source phase
            <select
              value={sourcePhase}
              aria-label="Source phase"
              onChange={(event) =>
                changeFilter("sourcePhase", event.target.value)
              }
            >
              <option value="">All phases</option>
              {SOURCE_PHASES.map((value) => (
                <option key={value} value={value}>
                  {formatLabel(value)}
                </option>
              ))}
            </select>
          </label>
          <div className="filter-actions">
            <button type="submit" className="button primary">
              Find case
            </button>
            <button type="button" className="button ghost" onClick={clearFilters}>
              Clear filters
            </button>
          </div>
        </form>
        <p className="field-hint">
          Status, result, and source phase filter the list on the server. Find
          case opens one investigation by its exact id.
        </p>

        {listError && (
          <p className="form-error" role="alert">
            {listError}
          </p>
        )}
        {listLoading && <p>Loading cases…</p>}
        {!listLoading && list && list.items.length === 0 && (
          <EmptyState
            title="No investigations"
            message="No cases match these filters."
          />
        )}
        {list && list.items.length > 0 && (
          <>
            <DataTable headers={TABLE_HEADERS}>
              {list.items.map((item) => (
                <tr key={item.caseId}>
                  <td>
                    <button
                      type="button"
                      className="link-button"
                      onClick={() => openCase(item.caseId)}
                    >
                      {item.caseId}
                    </button>
                  </td>
                  <td>{formatLabel(item.sourcePhase)}</td>
                  <td>
                    <StatusText status={statusTone(item.status)}>
                      {formatLabel(item.status)}
                    </StatusText>
                  </td>
                  <td>
                    {item.resultStatus ? (
                      <StatusText status={statusTone(item.resultStatus)}>
                        {formatLabel(item.resultStatus)}
                      </StatusText>
                    ) : (
                      "\u2014"
                    )}
                  </td>
                  <td>{item.attempts ?? "\u2014"}</td>
                  <td>{formatDateTime(item.receivedAt)}</td>
                  <td>{formatDateTime(item.finishedAt)}</td>
                  <td>{formatDateTime(item.deliveredAt)}</td>
                </tr>
              ))}
            </DataTable>
            <div className="pager">
              <span>
                {rangeStart}–{rangeEnd} of {list.total}
              </span>
              <div>
                <button
                  type="button"
                  className="button ghost"
                  onClick={() => {
                    setListLoading(true);
                    setPage((current) => Math.max(0, current - 1));
                  }}
                  disabled={page === 0 || listLoading}
                >
                  Previous
                </button>
                <button
                  type="button"
                  className="button ghost"
                  onClick={() => {
                    setListLoading(true);
                    setPage((current) => current + 1);
                  }}
                  disabled={totalPages === 0 || page + 1 >= totalPages || listLoading}
                >
                  Next
                </button>
              </div>
            </div>
          </>
        )}
      </section>

      <section className="page-section" aria-labelledby="anomalies-heading">
        <h2 id="anomalies-heading">Anomalies</h2>
        {anomaliesState.error && (
          <p className="form-error" role="alert">
            {anomaliesState.error}
          </p>
        )}
        {anomaliesState.loading && !anomalies && <p>Loading anomaly summary…</p>}
        {anomalies && (
          <div className="section-grid">
            <KpiTile
              title="Cases from anomalies"
              value={anomalies.casesFromAnomalies}
              subtitle="Investigation cases with source phase Phase 6"
            />
            <ChartCard
              title="Anomaly data"
              subtitle="Availability reported by the investigations API"
            >
              {anomalyValue && isUnavailable(anomalyValue) ? (
                <EmptyState
                  title={formatLabel(anomalyValue.reason)}
                  message={unavailableMessage(anomalyValue.reason)}
                />
              ) : (
                <EmptyState
                  title="Anomaly details"
                  message="The summary did not include an anomaly breakdown."
                />
              )}
            </ChartCard>
          </div>
        )}
      </section>

      {selectedCaseId && (
        <SidePanel
          title={selectedCaseId}
          onClose={closeCase}
        >
          {detailLoading && <p>Loading investigation…</p>}
          {detailError && (
            <p className="form-error" role="alert">
              {detailError}
            </p>
          )}
          {detail && <DetailBody detail={detail} />}
        </SidePanel>
      )}
    </div>
  );
}

function DetailBody({ detail }: { detail: InvestigationDetail }) {
  return (
    <div className="detail-body">
      <dl className="detail-list">
        <div>
          <dt>Case ID</dt>
          <dd>{detail.caseId}</dd>
        </div>
        <div>
          <dt>Source phase</dt>
          <dd>{formatLabel(detail.sourcePhase)}</dd>
        </div>
        <div>
          <dt>Status</dt>
          <dd>
            <StatusText status={statusTone(detail.status)}>
              {formatLabel(detail.status)}
            </StatusText>
          </dd>
        </div>
        <div>
          <dt>Received</dt>
          <dd>{formatDateTime(detail.receivedAt)}</dd>
        </div>
        <div>
          <dt>Finished</dt>
          <dd>{formatDateTime(detail.finishedAt)}</dd>
        </div>
        <div>
          <dt>Delivered</dt>
          <dd>{formatDateTime(detail.deliveredAt)}</dd>
        </div>
        <div>
          <dt>Delivery attempts</dt>
          <dd>{detail.deliveryAttempts}</dd>
        </div>
      </dl>

      <h3>Transaction IDs</h3>
      {detail.transactionIds.length === 0 ? (
        <p>None</p>
      ) : (
        <ul className="plain-list">
          {detail.transactionIds.map((id) => (
            <li key={id}>{id}</li>
          ))}
        </ul>
      )}

      <h3>Result</h3>
      {detail.result ? (
        <>
          <p>
            <StatusText status={statusTone(detail.result.status)}>
              {formatLabel(detail.result.status)}
            </StatusText>
          </p>
          <dl className="detail-list">
            <div>
              <dt>Root cause</dt>
              <dd>{detail.result.rootCause || "\u2014"}</dd>
            </div>
            <div>
              <dt>Failure reason</dt>
              <dd>{detail.result.failureReason || "\u2014"}</dd>
            </div>
            <div>
              <dt>Attempts</dt>
              <dd>{detail.result.attempts}</dd>
            </div>
            <div>
              <dt>Model</dt>
              <dd>{detail.result.model || "\u2014"}</dd>
            </div>
            <div>
              <dt>Investigated</dt>
              <dd>{formatDateTime(detail.result.investigatedAt)}</dd>
            </div>
          </dl>
          <h3>Cited evidence</h3>
          <EvidenceList items={detail.result.citedEvidence} />
          <h3>Examined evidence</h3>
          <EvidenceList items={detail.result.examinedEvidence} />
        </>
      ) : (
        <p>This case does not have an investigation result yet.</p>
      )}

      {detail.lastError && (
        <>
          <h3>Last error</h3>
          <p className="form-error">{detail.lastError}</p>
        </>
      )}
    </div>
  );
}

function EvidenceList({ items }: { items: EvidenceView[] | null | undefined }) {
  if (!items || items.length === 0) {
    return <p>None</p>;
  }

  return (
    <ul className="plain-list">
      {items.map((item) => (
        <li key={`${item.kind}-${item.refId}`}>
          {formatLabel(item.kind)} · {item.refId}
        </li>
      ))}
    </ul>
  );
}
