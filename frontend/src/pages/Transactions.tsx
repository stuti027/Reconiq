// Page 2: Transactions & Reconciliation (part 7.2.2, wireframe 03). Data: contract 2.6-2.8.

import { useCallback, useEffect, useState } from "react";
import { ArcElement, BarElement, CategoryScale, Chart as ChartJS, Legend, LinearScale, Tooltip } from "chart.js";
import { Bar, Doughnut } from "react-chartjs-2";

import { ChartCard } from "../components/ChartCard";
import { EmptyState } from "../components/EmptyState";
import { SidePanel } from "../components/SidePanel";
import { formatCount, formatIstDateTime, formatIstTime, formatMoney, formatRate, formatSeconds, istDayEnd, istDayStart } from "../contract/display";
import { reasonText } from "../contract/reasons";
import {
  fetchMatchSummary,
  fetchTransactionDetail,
  fetchTransactions,
  fetchTransactionStats,
  NO_FILTERS,
  type MatchSummary,
  type TransactionDetail,
  type TransactionFilters,
  type TransactionRow,
  type TransactionStats,
} from "../contract/transactions";
import { isUnavailable, type Maybe, type PageResult } from "../contract/types";
import { chartColors } from "../theme/colors";
import "./Transactions.css";

ChartJS.register(ArcElement, BarElement, CategoryScale, LinearScale, Tooltip, Legend);

const PAGE_SIZE = 25;
const NOT_AVAILABLE = "Not available yet";
const STATUSES = ["COMPLETED", "FAILED", "PENDING", "UNKNOWN"];
const STATUS_COLOUR: Record<string, string> = {
  COMPLETED: chartColors.completed,
  FAILED: chartColors.failed,
  PENDING: chartColors.pending,
  UNKNOWN: chartColors.unknown,
};

/** The text versions are darker than the chart ones, to stay readable at small sizes. */
const STATUS_TONE: Record<string, string> = { COMPLETED: "success", FAILED: "danger", PENDING: "warning" };

const MATCH: Record<string, { label: string; tone: "success" | "warning" | "danger" | "info"; colour: string }> = {
  MATCHED: { label: "Matched", tone: "success", colour: chartColors.completed },
  MATCHED_WITH_DIFFERENCE: { label: "Amount differs", tone: "warning", colour: chartColors.pending },
  UNMATCHED: { label: "Unmatched", tone: "danger", colour: chartColors.failed },
  DUPLICATE: { label: "Duplicate", tone: "info", colour: chartColors.unknown },
};
const matchLabel = (status: string) => MATCH[status]?.label ?? status;

/** Wireframe 03 shows PAYMENT_GATEWAY as "GATEWAY". Display only; filters send the real value. */
const sourceLabel = (source: string) => (source === "PAYMENT_GATEWAY" ? "GATEWAY" : source);

type SortColumn = "eventTimestamp" | "source" | "merchantId" | "amount" | "canonicalStatus";

const COLUMNS: { label: string; sort?: SortColumn }[] = [
  { label: "Time (IST)", sort: "eventTimestamp" },
  { label: "Event id" },
  { label: "Transaction id" },
  { label: "Source", sort: "source" },
  { label: "Merchant", sort: "merchantId" },
  { label: "Amount", sort: "amount" },
  { label: "Status", sort: "canonicalStatus" },
  { label: "Match result" },
];

/** Loads something whenever its inputs change; ignores answers that arrive after newer requests. */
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

function StatusLabel({ status }: { status: string }) {
  return (
    <span className={`status-text status-${STATUS_TONE[status] ?? "info"}`}>
      {status}
    </span>
  );
}

function FilterBar({
  filters,
  facets,
  onChange,
}: {
  filters: TransactionFilters;
  facets: TransactionStats | null;
  onChange: (f: TransactionFilters) => void;
}) {
  const [fromDay, setFromDay] = useState("");
  const [toDay, setToDay] = useState("");
  const [search, setSearch] = useState(filters.q);
  const dateError = fromDay && toDay && fromDay > toDay ? "The start date is after the end date" : null;

  // IST days -> UTC instants. The end day is included, so "to" is the midnight after it.
  const applyDates = (nextFrom: string, nextTo: string) => {
    setFromDay(nextFrom);
    setToDay(nextTo);
    if (nextFrom && nextTo && nextFrom > nextTo) return; // shown as an error, not applied
    onChange({ ...filters, from: nextFrom ? istDayStart(nextFrom) : "", to: nextTo ? istDayEnd(nextTo) : "" });
  };

  // Apply the id search 400 ms after typing stops.
  useEffect(() => {
    const timer = window.setTimeout(() => {
      if (search.trim() !== filters.q) onChange({ ...filters, q: search.trim() });
    }, 400);
    return () => window.clearTimeout(timer);
  }, [search, filters, onChange]);

  const sources = facets?.bySource.map((s) => s.key) ?? [];
  const currencies = facets?.amountByCurrency.map((c) => c.currency) ?? [];
  const merchants = facets?.topMerchants.map((m) => m.key) ?? [];

  return (
    <section className="filter-bar" aria-label="Filters">
      <label>
        From
        <input type="date" value={fromDay} onChange={(e) => applyDates(e.target.value, toDay)} />
      </label>
      <label>
        To
        <input type="date" value={toDay} onChange={(e) => applyDates(fromDay, e.target.value)} />
      </label>
      <label>
        Source
        <select value={filters.source} onChange={(e) => onChange({ ...filters, source: e.target.value })}>
          <option value="">All</option>
          {sources.map((s) => (
            <option key={s} value={s}>
              {sourceLabel(s)}
            </option>
          ))}
        </select>
      </label>
      <label>
        Merchant
        <input
          list="tx-merchants"
          value={filters.merchant}
          placeholder="All"
          onChange={(e) => onChange({ ...filters, merchant: e.target.value.trim() })}
        />
        <datalist id="tx-merchants">
          {merchants.map((m) => (
            <option key={m} value={m} />
          ))}
        </datalist>
      </label>
      <label>
        Status
        <select value={filters.status} onChange={(e) => onChange({ ...filters, status: e.target.value })}>
          <option value="">All</option>
          {STATUSES.map((s) => (
            <option key={s} value={s}>
              {s}
            </option>
          ))}
        </select>
      </label>
      <label>
        Currency
        <select value={filters.currency} onChange={(e) => onChange({ ...filters, currency: e.target.value })}>
          <option value="">All</option>
          {currencies.map((c) => (
            <option key={c} value={c}>
              {c}
            </option>
          ))}
        </select>
      </label>
      <label>
        Match result
        <select value={filters.match} onChange={(e) => onChange({ ...filters, match: e.target.value })}>
          <option value="">All</option>
          {Object.entries(MATCH).map(([status, m]) => (
            <option key={status} value={status}>
              {m.label}
            </option>
          ))}
        </select>
      </label>
      <label className="tx-search">
        Search
        <input
          type="search"
          value={search}
          placeholder="Search event id or transaction id"
          onChange={(e) => setSearch(e.target.value)}
        />
      </label>
      {dateError && <p className="tx-error">{dateError}</p>}
    </section>
  );
}

function StatusChart({ stats }: { stats: TransactionStats }) {
  const total = stats.byCanonicalStatus.reduce((sum, s) => sum + s.count, 0);
  const latency = stats.normalizationLatency;
  return (
    <>
      <div className="tx-doughnut">
        <Doughnut
          data={{
            labels: stats.byCanonicalStatus.map((s) => s.key),
            datasets: [
              {
                data: stats.byCanonicalStatus.map((s) => s.count),
                backgroundColor: stats.byCanonicalStatus.map((s) => STATUS_COLOUR[s.key] ?? chartColors.unknown),
                borderWidth: 2,
              },
            ],
          }}
          options={{ responsive: true, maintainAspectRatio: false, cutout: "80%", plugins: { legend: { position: "bottom", labels: { boxWidth: 10, boxHeight: 10 } } } }}
        />
        <span className="tx-doughnut-total">{formatCount(total)}</span>
      </div>
      <p className="tx-note">
        Normalization latency:{" "}
        {isUnavailable(latency)
          ? reasonText(latency.reason)
          : `median ${formatSeconds(latency.medianSeconds)}, max ${formatSeconds(latency.maxSeconds)}`}
      </p>
    </>
  );
}

/** All transactions, whatever the filters say: the match rate is only meaningful over all of them. */
function MatchChart({ summary }: { summary: Maybe<MatchSummary> }) {
  if (isUnavailable(summary) || isUnavailable(summary.matchRate)) {
    const reason = isUnavailable(summary) ? summary.reason : isUnavailable(summary.matchRate) ? summary.matchRate.reason : "";
    return (
      <div className="tx-missing">
        <strong>{NOT_AVAILABLE}</strong>
        <span>{reasonText(reason)}</span>
      </div>
    );
  }
  return (
    <>
      <div className="tx-doughnut">
        <Doughnut
          data={{
            labels: summary.byStatus.map((s) => matchLabel(s.key)),
            datasets: [
              {
                data: summary.byStatus.map((s) => s.count),
                backgroundColor: summary.byStatus.map((s) => MATCH[s.key]?.colour ?? chartColors.unknown),
                borderWidth: 2,
              },
            ],
          }}
          options={{ responsive: true, maintainAspectRatio: false, cutout: "80%", plugins: { legend: { position: "bottom", labels: { boxWidth: 10, boxHeight: 10 } } } }}
        />
        <span className="tx-doughnut-total">{formatCount(summary.withResult)}</span>
      </div>
      <p className="tx-note">
        Match rate {formatRate(summary.matchRate)} of all {formatCount(summary.transactions)} transactions.{" "}
        {formatCount(summary.transactions - summary.withResult)} have no result yet.
      </p>
    </>
  );
}

function SourceChart({ stats }: { stats: TransactionStats }) {
  return (
    <div className="tx-chart">
      <Bar
        data={{
          labels: stats.bySource.map((s) => sourceLabel(s.key)),
          datasets: [{ data: stats.bySource.map((s) => s.count), backgroundColor: chartColors.series, maxBarThickness: 56 }],
        }}
        options={{
          responsive: true,
          maintainAspectRatio: false,
          plugins: { legend: { display: false } },
          scales: { x: { grid: { display: false } }, y: { beginAtZero: true, border: { display: false }, ticks: { precision: 0 } } },
        }}
      />
    </div>
  );
}

function MerchantChart({ stats }: { stats: TransactionStats }) {
  if (stats.topMerchants.length === 0) return <p className="tx-muted">No merchants in this selection.</p>;
  return (
    <div className="tx-chart tx-chart-tall">
      <Bar
        data={{
          labels: stats.topMerchants.map((m) => m.key),
          datasets: [{ data: stats.topMerchants.map((m) => m.count), backgroundColor: chartColors.series, maxBarThickness: 14 }],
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

function CurrencyTable({ stats }: { stats: TransactionStats }) {
  return (
    <table className="tx-currency">
      <thead>
        <tr>
          <th>Currency</th>
          <th>Rows</th>
          <th>Total</th>
        </tr>
      </thead>
      <tbody>
        {stats.amountByCurrency.map((c) => (
          <tr key={c.currency}>
            <td>{c.currency}</td>
            <td>{formatCount(c.count)}</td>
            <td>{formatMoney(c.total.value, c.total.currency).replace(`${c.currency} `, "")}</td>
          </tr>
        ))}
        {stats.withoutAmount > 0 && (
          <tr>
            <td>(none)</td>
            <td>{formatCount(stats.withoutAmount)}</td>
            <td>-</td>
          </tr>
        )}
      </tbody>
    </table>
  );
}

function DetailPanel({ eventId, onClose }: { eventId: string; onClose: () => void }) {
  const detail = useLoad<TransactionDetail>(() => fetchTransactionDetail(eventId), [eventId]);

  // Esc closes the panel.
  useEffect(() => {
    const onKey = (e: KeyboardEvent) => {
      if (e.key === "Escape") onClose();
    };
    window.addEventListener("keydown", onKey);
    return () => window.removeEventListener("keydown", onKey);
  }, [onClose]);

  const d = detail.data;
  return (
    <SidePanel title={eventId} onClose={onClose}>
      {detail.error && <EmptyState title="Can't load this transaction" message={detail.error} />}
      {!d && !detail.error && <p className="tx-muted">Loading...</p>}
      {d && (
        <div className="tx-detail">
          <section>
            <h3>Raw event (Phase 1)</h3>
            {isUnavailable(d.raw) ? (
              <p className="tx-muted">{reasonText(d.raw.reason)}</p>
            ) : (
              <>
                <p className="tx-muted">
                  {d.raw.eventType ?? "-"}, ingested {d.raw.ingestedAt ? formatIstDateTime(d.raw.ingestedAt) + " IST" : "-"}
                </p>
                <pre className="tx-json">{JSON.stringify(d.raw.rawPayload, null, 2)}</pre>
              </>
            )}
          </section>
          <section>
            <h3>Canonical row (Phase 2)</h3>
            <table className="tx-kv">
              <tbody>
                {Object.entries(d.canonical).map(([key, value]) => (
                  <tr key={key}>
                    <th>{key}</th>
                    <td>
                      {value === null
                        ? "-"
                        : key === "amount"
                          ? formatMoney((value as { value: string }).value, (value as { currency: string }).currency)
                          : key === "eventTimestamp" || key === "processedAt"
                            ? `${formatIstDateTime(String(value))} IST`
                            : String(value)}
                    </td>
                  </tr>
                ))}
              </tbody>
            </table>
          </section>
          <section>
            <h3>Match results</h3>
            {isUnavailable(d.matchResults) ? (
              <EmptyState title={NOT_AVAILABLE} message={reasonText(d.matchResults.reason)} />
            ) : d.matchResults.length === 0 ? (
              <p className="tx-muted">Phase 3 has no result for this transaction yet.</p>
            ) : (
              d.matchResults.map((m, i) => (
                <table className="tx-kv" key={i}>
                  <tbody>
                    <tr>
                      <th>{matchLabel(m.status)}</th>
                      <td>
                        {m.strategy}, {formatIstDateTime(m.matchedAt)} IST
                      </td>
                    </tr>
                    <tr>
                      <th>Matched against</th>
                      <td>{(eventId === m.gatewayEventId ? m.bankEventId : m.gatewayEventId) ?? "Nothing"}</td>
                    </tr>
                  </tbody>
                </table>
              ))
            )}
          </section>
        </div>
      )}
    </SidePanel>
  );
}

function TransactionsTable({
  result,
  sort,
  onSort,
  page,
  onPage,
  onOpen,
}: {
  result: PageResult<TransactionRow>;
  sort: { column: SortColumn; ascending: boolean };
  onSort: (column: SortColumn) => void;
  page: number;
  onPage: (page: number) => void;
  onOpen: (eventId: string) => void;
}) {
  const pages = Math.max(1, Math.ceil(result.total / result.size));
  return (
    <>
      <div className="data-table-wrapper">
        <table className="data-table tx-table">
          <thead>
            <tr>
              {COLUMNS.map((col) => (
                <th key={col.label}>
                  {col.sort ? (
                    <button type="button" className="tx-sort" onClick={() => onSort(col.sort as SortColumn)}>
                      {col.label}
                      {sort.column === col.sort ? (sort.ascending ? " ▲" : " ▼") : ""}
                    </button>
                  ) : (
                    col.label
                  )}
                </th>
              ))}
            </tr>
          </thead>
          <tbody>
            {result.items.map((row) => (
              <tr key={row.eventId} className="tx-row" onClick={() => onOpen(row.eventId)} tabIndex={0}
                onKeyDown={(e) => (e.key === "Enter" ? onOpen(row.eventId) : undefined)}>
                <td>{formatIstDateTime(row.eventTimestamp)}</td>
                <td>{row.eventId}</td>
                <td>{row.transactionId}</td>
                <td>{sourceLabel(row.source)}</td>
                <td>{row.merchantId ?? "-"}</td>
                <td className="tx-amount">{row.amount ? formatMoney(row.amount.value, row.amount.currency) : "-"}</td>
                <td>
                  <StatusLabel status={row.canonicalStatus} />
                </td>
                <td>
                  {row.matchStatus ? (
                    <span className={`status-text status-${MATCH[row.matchStatus]?.tone ?? "info"}`}>{matchLabel(row.matchStatus)}</span>
                  ) : (
                    <span className="tx-muted">-</span>
                  )}
                </td>
              </tr>
            ))}
          </tbody>
        </table>
      </div>
      {result.items.length === 0 && <EmptyState title="No transactions" message="Nothing matches these filters." />}
      <div className="pager">
        <button type="button" className="button ghost" disabled={page === 0} onClick={() => onPage(page - 1)}>
          Previous
        </button>
        <span>
          Page {formatCount(page + 1)} of {formatCount(pages)}
        </span>
        <button type="button" className="button ghost" disabled={page + 1 >= pages} onClick={() => onPage(page + 1)}>
          Next
        </button>
      </div>
    </>
  );
}

export default function Transactions() {
  const [filters, setFilters] = useState<TransactionFilters>(NO_FILTERS);
  const [tick, setTick] = useState(0); // Refresh: reload with the same filters, sort and page
  const [sort, setSort] = useState<{ column: SortColumn; ascending: boolean }>({ column: "eventTimestamp", ascending: false });
  const [page, setPage] = useState(0);
  const [openEvent, setOpenEvent] = useState<string | null>(null);
  const [loadedAt, setLoadedAt] = useState<string | null>(null);

  const sortParam = `${sort.column},${sort.ascending ? "asc" : "desc"}`;
  const facets = useLoad(() => fetchTransactionStats(NO_FILTERS), [tick]);
  const matches = useLoad(fetchMatchSummary, [tick]);
  const stats = useLoad(() => fetchTransactionStats(filters), [filters, tick]);
  const rows = useLoad(
    () => fetchTransactions(filters, page, PAGE_SIZE, sortParam).finally(() => setLoadedAt(new Date().toISOString())),
    [filters, page, sortParam, tick],
  );

  // Stable, so the search box's debounce isn't restarted by every re-render.
  const changeFilters = useCallback((next: TransactionFilters) => {
    setFilters(next);
    setPage(0);
  }, []);
  const changeSort = (column: SortColumn) => {
    setSort((s) => (s.column === column ? { column, ascending: !s.ascending } : { column, ascending: column !== "eventTimestamp" }));
    setPage(0);
  };

  const s = stats.data;
  return (
    <div className="tx-page">
      <div className="page-header">
        <h1>Transactions &amp; reconciliation</h1>
        <div className="header-actions">
          <button type="button" className="button primary" onClick={() => setTick((t) => t + 1)}>
            Refresh
          </button>
          {loadedAt && <span className="tx-muted">Updated {formatIstTime(loadedAt)} IST</span>}
        </div>
      </div>

      <FilterBar filters={filters} facets={facets.data} onChange={changeFilters} />

      {stats.error && !s && <EmptyState title="Can't load the charts" message={stats.error} />}

      <div className="tx-cards">
        <ChartCard title="Canonical status">{s ? <StatusChart stats={s} /> : <p className="tx-muted">{stats.error ?? "Loading..."}</p>}</ChartCard>
        <ChartCard title="Events by source">{s ? <SourceChart stats={s} /> : <p className="tx-muted">{stats.error ?? "Loading..."}</p>}</ChartCard>
        <ChartCard title="Match results" subtitle="Latest per transaction, filters not applied">
          {matches.data ? <MatchChart summary={matches.data} /> : <p className="tx-muted">{matches.error ?? "Loading..."}</p>}
        </ChartCard>
        <ChartCard title="Amount by currency" subtitle="Never added across currencies">
          {s ? <CurrencyTable stats={s} /> : <p className="tx-muted">{stats.error ?? "Loading..."}</p>}
        </ChartCard>
        <ChartCard title="Top merchants" subtitle="By number of transactions">
          {s ? <MerchantChart stats={s} /> : <p className="tx-muted">{stats.error ?? "Loading..."}</p>}
        </ChartCard>
      </div>

      <section className="chart-card">
        <div className="tx-table-header">
          <h3>Transactions</h3>
          {rows.data && (
            <span className="tx-muted">
              {formatCount(rows.data.total)} rows, {PAGE_SIZE} per page
            </span>
          )}
        </div>
        {rows.error && <EmptyState title="Can't load the transactions" message={rows.error} />}
        {rows.data && (
          <TransactionsTable
            result={rows.data}
            sort={sort}
            onSort={changeSort}
            page={page}
            onPage={setPage}
            onOpen={setOpenEvent}
          />
        )}
        <p className="tx-note">
          Click a row to see the raw event (Phase 1) next to the canonical row (Phase 2). Match results show "-" until
          Phase 3 stores its results.
        </p>
      </section>

      {openEvent && <DetailPanel eventId={openEvent} onClose={() => setOpenEvent(null)} />}
    </div>
  );
}
