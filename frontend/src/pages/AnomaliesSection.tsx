// Anomalies part of the Investigations page (part 7.6.4): what Phase 6 scored and flagged. Data: contract 2.12.

import { useCallback, useEffect, useState } from "react";
import { BarElement, CategoryScale, Chart as ChartJS, Legend, LinearScale, Tooltip } from "chart.js";
import { Bar } from "react-chartjs-2";

import { ChartCard } from "../components/ChartCard";
import { EmptyState } from "../components/EmptyState";
import { KpiTile } from "../components/KpiTile";
import { SidePanel } from "../components/SidePanel";
import { StatusText } from "../components/StatusText";
import {
  fetchAnomalies,
  fetchAnomaliesSummary,
  fetchAnomalyDetail,
  PATTERN_CODES,
  patternLabel,
  type AnomalyDetail,
  type AnomalyFilters,
  type AnomalyRow,
  type AnomalyStats,
} from "../contract/anomalies";
import { formatCount, formatIstDateTime, formatIstTime, formatMoney, formatRate } from "../contract/display";
import { reasonText } from "../contract/reasons";
import { isUnavailable, type KeyCount, type PageResult } from "../contract/types";
import { formatLabel } from "../lib/investigations";
import { usePolling } from "../lib/usePolling";
import { chartColors } from "../theme/colors";
import "./AnomaliesSection.css";

ChartJS.register(BarElement, CategoryScale, LinearScale, Tooltip, Legend);

const POLL_MS = 30_000;
const PAGE_SIZE = 25;
const NOT_AVAILABLE = "Not available yet";
const FLAGGED_ONLY: AnomalyFilters = { flagged: "true", pattern: "", q: "" };

const scoreText = (score: number | null) => (score === null ? "-" : score.toFixed(2));
const errorText = (e: unknown) => (e instanceof Error ? e.message : "Request failed");

function Verdict({ flagged }: { flagged: boolean }) {
  return <StatusText status={flagged ? "danger" : "info"}>{flagged ? "Flagged" : "Not flagged"}</StatusText>;
}

function KeyNumbers({ stats }: { stats: AnomalyStats }) {
  return (
    <>
      <KpiTile title="Transactions scored" value={formatCount(stats.scored)} subtitle={`Last at ${formatIstDateTime(stats.lastScoredAt)} IST`} />
      <KpiTile title="Flagged" value={formatCount(stats.flagged)} subtitle="By their latest result" />
      <KpiTile title="Anomaly rate" value={formatRate(stats.anomalyRate)} subtitle={`${formatCount(stats.flagged)} of ${formatCount(stats.scored)} scored`} />
      <KpiTile title="Flagged by a pattern" value={formatCount(stats.flaggedByPattern)} subtitle={`${formatCount(stats.flaggedByScoreOnly)} more by model score alone`} />
    </>
  );
}

function ScoreChart({ stats }: { stats: AnomalyStats }) {
  const buckets = stats.scoreDistribution;
  return (
    <div className="an-chart">
      <Bar
        aria-label="Number of transactions in each model score range, flagged and not flagged"
        data={{
          labels: buckets.map((b) => `${b.from.toFixed(1)}-${b.to.toFixed(1)}`),
          datasets: [
            { label: "Not flagged", data: buckets.map((b) => b.notFlagged), backgroundColor: chartColors.unknown },
            { label: "Flagged", data: buckets.map((b) => b.flagged), backgroundColor: chartColors.failed },
          ].map((set) => ({ ...set, maxBarThickness: 56, borderColor: "#fff", borderWidth: 1 })),
        }}
        options={{
          responsive: true,
          maintainAspectRatio: false,
          interaction: { mode: "index", intersect: false },
          plugins: { legend: { position: "bottom", labels: { boxWidth: 10, boxHeight: 10 } } },
          scales: {
            x: { stacked: true, grid: { display: false }, title: { display: true, text: "Model score" } },
            y: { stacked: true, beginAtZero: true, border: { display: false }, ticks: { precision: 0 } },
          },
        }}
      />
    </div>
  );
}

function CountChart({ label, rows }: { label: string; rows: KeyCount[] }) {
  return (
    <div className="an-chart">
      <Bar
        aria-label={label}
        data={{
          labels: rows.map((r) => r.key),
          datasets: [{ label: "Flagged", data: rows.map((r) => r.count), backgroundColor: chartColors.series, maxBarThickness: 14 }],
        }}
        options={{
          indexAxis: "y",
          responsive: true,
          maintainAspectRatio: false,
          plugins: { legend: { display: false } },
          scales: { y: { grid: { display: false } }, x: { beginAtZero: true, border: { display: false }, ticks: { precision: 0 } } },
        }}
      />
    </div>
  );
}

function Charts({ stats }: { stats: AnomalyStats }) {
  return (
    <div className="an-charts">
      <ChartCard title="Model scores" subtitle="0 is normal, 1 is most unusual. A low score can still be flagged when a pattern matches.">
        <ScoreChart stats={stats} />
      </ChartCard>
      <ChartCard title="Patterns found" subtitle="On flagged transactions. One transaction can match several.">
        {stats.byPattern.length === 0 ? (
          <EmptyState title="No patterns" message="No flagged transaction matched a pattern." />
        ) : (
          <CountChart
            label="Flagged transactions per pattern"
            rows={stats.byPattern.map((p) => ({ key: patternLabel(p.key), count: p.count }))}
          />
        )}
      </ChartCard>
      <ChartCard title="Flagged by merchant" subtitle="Top 10 by number of flagged transactions">
        {stats.topMerchants.length === 0 ? (
          <EmptyState title="No merchants" message="No flagged transaction has a merchant." />
        ) : (
          <CountChart label="Flagged transactions per merchant" rows={stats.topMerchants} />
        )}
      </ChartCard>
    </div>
  );
}

function FilterBar({ filters, onChange }: { filters: AnomalyFilters; onChange: (next: AnomalyFilters) => void }) {
  const [search, setSearch] = useState(filters.q);

  // Apply the search 400 ms after typing stops.
  useEffect(() => {
    const timer = window.setTimeout(() => {
      if (search.trim() !== filters.q) onChange({ ...filters, q: search.trim() });
    }, 400);
    return () => window.clearTimeout(timer);
  }, [search, filters, onChange]);

  return (
    <section className="filter-bar" aria-label="Filters">
      <label>
        Show
        <select value={filters.flagged} onChange={(e) => onChange({ ...filters, flagged: e.target.value as AnomalyFilters["flagged"] })}>
          <option value="true">Flagged</option>
          <option value="false">Not flagged</option>
          <option value="">All scored</option>
        </select>
      </label>
      <label>
        Pattern
        <select value={filters.pattern} onChange={(e) => onChange({ ...filters, pattern: e.target.value })}>
          <option value="">Any</option>
          {PATTERN_CODES.map((code) => (
            <option key={code} value={code}>
              {patternLabel(code)}
            </option>
          ))}
        </select>
      </label>
      <label>
        Search
        <input
          type="search"
          value={search}
          maxLength={100}
          placeholder="Id or merchant"
          onChange={(e) => setSearch(e.target.value)}
        />
      </label>
    </section>
  );
}

function ResultsTable({ rows, onOpen }: { rows: AnomalyRow[]; onOpen: (eventId: string) => void }) {
  return (
    <div className="data-table-wrapper">
      <table className="data-table">
        <thead>
          <tr>
            <th>Scored (IST)</th>
            <th>Event id</th>
            <th>Merchant</th>
            <th className="an-number">Amount</th>
            <th className="an-number">Model score</th>
            <th>Result</th>
            <th>Patterns</th>
          </tr>
        </thead>
        <tbody>
          {rows.map((row) => (
            <tr key={row.eventId}>
              <td>{formatIstDateTime(row.scoredAt)}</td>
              <td>
                <button type="button" className="link-button" onClick={() => onOpen(row.eventId)}>
                  {row.eventId}
                </button>
              </td>
              <td>{row.merchantId ?? "-"}</td>
              <td className="an-number">{row.amount ? formatMoney(row.amount.value, row.amount.currency) : "-"}</td>
              <td className="an-number">{scoreText(row.anomalyScore)}</td>
              <td>
                <Verdict flagged={row.isAnomaly} />
              </td>
              <td className="an-patterns">{row.patternCodes.map(patternLabel).join(", ") || "-"}</td>
            </tr>
          ))}
        </tbody>
      </table>
    </div>
  );
}

function DetailPanel({ eventId, onClose }: { eventId: string; onClose: () => void }) {
  const [detail, setDetail] = useState<AnomalyDetail | null>(null);
  const [error, setError] = useState<string | null>(null);

  useEffect(() => {
    let current = true;
    fetchAnomalyDetail(eventId)
      .then((d) => current && setDetail(d))
      .catch((e: unknown) => current && setError(errorText(e)));
    return () => {
      current = false;
    };
  }, [eventId]);

  // Esc closes the panel.
  useEffect(() => {
    const onKey = (e: KeyboardEvent) => {
      if (e.key === "Escape") onClose();
    };
    window.addEventListener("keydown", onKey);
    return () => window.removeEventListener("keydown", onKey);
  }, [onClose]);

  const t = detail?.transaction;
  return (
    <SidePanel title={eventId} onClose={onClose}>
      {error && <EmptyState title="Can't load this result" message={error} />}
      {!detail && !error && <p className="an-muted">Loading...</p>}
      {detail && t && (
        <div className="detail-body">
          <dl className="detail-list">
            <div>
              <dt>Transaction id</dt>
              <dd>{t.transactionId}</dd>
            </div>
            <div>
              <dt>Amount</dt>
              <dd>{t.amount ? formatMoney(t.amount.value, t.amount.currency) : "-"}</dd>
            </div>
            <div>
              <dt>Merchant</dt>
              <dd>{t.merchantId ?? "-"}</dd>
            </div>
            <div>
              <dt>Source</dt>
              <dd>{t.source}</dd>
            </div>
            <div>
              <dt>Happened</dt>
              <dd>{formatIstDateTime(t.eventTimestamp)} IST</dd>
            </div>
          </dl>

          <h3>Investigation</h3>
          {isUnavailable(detail.cases) ? (
            <p>{reasonText(detail.cases.reason)}</p>
          ) : detail.cases.length === 0 ? (
            <p>Phase 6 hasn't opened a case for this transaction.</p>
          ) : (
            <ul className="plain-list">
              {detail.cases.map((c) => (
                <li key={c.caseId}>
                  {c.caseId}: {formatLabel(c.status)}
                  {c.resultStatus && `, result ${formatLabel(c.resultStatus)}`}
                </li>
              ))}
            </ul>
          )}

          <h3>{detail.results.length === 1 ? "Result" : `Results (${detail.results.length}, newest first)`}</h3>
          {detail.results.map((r) => (
            <dl className="detail-list" key={r.anomalyId}>
              <div>
                <dt>{formatIstDateTime(r.scoredAt)}</dt>
                <dd>
                  <Verdict flagged={r.isAnomaly} />
                </dd>
              </div>
              <div>
                <dt>Model score (0 to 1)</dt>
                <dd>{scoreText(r.anomalyScore)}</dd>
              </div>
              <div>
                <dt>Pattern score (0 to 4)</dt>
                <dd>{r.patternScore ?? "-"}</dd>
              </div>
              <div>
                <dt>Patterns</dt>
                <dd>{r.patternCodes.map(patternLabel).join(", ") || "None"}</dd>
              </div>
              <div>
                <dt>Method</dt>
                <dd>{r.detectionMethod}</dd>
              </div>
              <div>
                <dt>Model version</dt>
                <dd>{r.modelVersion ?? "-"}</dd>
              </div>
            </dl>
          ))}
        </div>
      )}
    </SidePanel>
  );
}

function AnomaliesBody({ onRefresh }: { onRefresh: () => void }) {
  const summary = usePolling(fetchAnomaliesSummary, POLL_MS);
  const [filters, setFilters] = useState<AnomalyFilters>(FLAGGED_ONLY);
  const [page, setPage] = useState(0);
  const [rows, setRows] = useState<PageResult<AnomalyRow> | null>(null);
  const [rowsError, setRowsError] = useState<string | null>(null);
  const [loadedAt, setLoadedAt] = useState<string | null>(null);
  const [openEvent, setOpenEvent] = useState<string | null>(null);

  const s = summary.data;
  const stats = s && !isUnavailable(s.anomalies) ? s.anomalies : null;
  const hasStats = stats !== null;

  // Ask for the list only once there are results: without Phase 6's table it can only fail.
  useEffect(() => {
    if (!hasStats) return;
    let current = true;
    fetchAnomalies(filters, page, PAGE_SIZE)
      .then((body) => {
        if (!current) return;
        setRows(body);
        setRowsError(null);
        setLoadedAt(new Date().toISOString());
      })
      .catch((e: unknown) => current && setRowsError(errorText(e)));
    return () => {
      current = false;
    };
  }, [filters, page, hasStats]);

  // Stable, so the search box's delay isn't restarted by every render.
  const changeFilters = useCallback((next: AnomalyFilters) => {
    setFilters(next);
    setPage(0);
  }, []);
  const closePanel = useCallback(() => setOpenEvent(null), []);

  const pages = rows ? Math.max(1, Math.ceil(rows.total / rows.size)) : 1;
  return (
    <section className="an-section" aria-labelledby="phase6-heading">
      <div className="page-header">
        <div>
          <h2 id="phase6-heading">Anomalies</h2>
          <p>Transactions Phase 6 scored, and the ones it flagged as unusual. A flag is a reason to look, not proof of fraud.</p>
        </div>
        <div className="header-actions">
          <button type="button" className="button ghost" onClick={onRefresh}>
            Refresh
          </button>
          {loadedAt && <span>Updated {formatIstTime(loadedAt)} IST</span>}
        </div>
      </div>

      {summary.loading && !s && <p className="an-muted">Loading...</p>}
      {summary.error && !s && <EmptyState title="Can't load the anomalies" message={summary.error} />}

      {s && (
        <section className="kpi-strip" aria-label="Key numbers">
          {stats && <KeyNumbers stats={stats} />}
          <KpiTile
            title="Sent to investigation"
            value={isUnavailable(s.casesFromAnomalies) ? NOT_AVAILABLE : formatCount(s.casesFromAnomalies)}
            subtitle={isUnavailable(s.casesFromAnomalies) ? reasonText(s.casesFromAnomalies.reason) : "Cases opened by Phase 6"}
          />
        </section>
      )}
      {s && isUnavailable(s.anomalies) && (
        <EmptyState title="No anomaly results yet" message={`${reasonText(s.anomalies.reason)}. They appear here once Phase 6 scores a transaction.`} />
      )}

      {stats && (
        <>
          <Charts stats={stats} />
          <section aria-labelledby="results-heading">
            <div className="an-table-header">
              <h3 id="results-heading">Scored transactions</h3>
              {rows && <span className="an-muted">{formatCount(rows.total)} found, newest first</span>}
            </div>
            <FilterBar filters={filters} onChange={changeFilters} />
            {rowsError && <EmptyState title="Can't load the list" message={rowsError} />}
            {rows && !rowsError && rows.items.length === 0 && <EmptyState title="No transactions" message="Nothing matches these filters." />}
            {rows && !rowsError && rows.items.length > 0 && (
              <>
                <ResultsTable rows={rows.items} onOpen={setOpenEvent} />
                <div className="pager">
                  <button type="button" className="button ghost" disabled={page === 0} onClick={() => setPage(page - 1)}>
                    Previous
                  </button>
                  <span>
                    Page {formatCount(page + 1)} of {formatCount(pages)}
                  </span>
                  <button type="button" className="button ghost" disabled={page + 1 >= pages} onClick={() => setPage(page + 1)}>
                    Next
                  </button>
                </div>
              </>
            )}
          </section>
        </>
      )}

      {openEvent && <DetailPanel key={openEvent} eventId={openEvent} onClose={closePanel} />}
    </section>
  );
}

/** Refresh remounts the body, which reloads everything. */
export default function AnomaliesSection() {
  const [version, setVersion] = useState(0);
  return <AnomaliesBody key={version} onRefresh={() => setVersion((v) => v + 1)} />;
}
