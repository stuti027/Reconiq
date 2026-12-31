// Page 1: Overview & System Health (part 7.1.3, wireframe 02). Data: contract 2.2-2.5.

import { useState } from "react";
import { Link, useNavigate } from "react-router-dom";
import {
  CategoryScale,
  Chart as ChartJS,
  Filler,
  LinearScale,
  LineElement,
  PointElement,
  Tooltip,
} from "chart.js";
import { Line } from "react-chartjs-2";

import { useAuth } from "../auth/AuthContext";
import { navigationItems } from "../auth/roles";
import { ChartCard } from "../components/ChartCard";
import { EmptyState } from "../components/EmptyState";
import { KpiTile } from "../components/KpiTile";
import { StatusText } from "../components/StatusText";
import { usePolling } from "../lib/usePolling";
import { fetchAnomaliesSummary, type AnomaliesSummary } from "../contract/anomalies";
import { formatAge, formatCount, formatDay, formatIstTime, formatRate } from "../contract/display";
import {
  fetchFunnel,
  fetchHealth,
  fetchOverview,
  fetchRuntimeCounters,
  type FunnelStage,
  type HealthStatus,
  type OverviewResponse,
  type RuntimeCounters,
  type ServiceHealth,
} from "../contract/overview";
import { reasonText } from "../contract/reasons";
import { isUnavailable, type Maybe } from "../contract/types";
import { chartColors } from "../theme/colors";
import "./Overview.css";

ChartJS.register(CategoryScale, LinearScale, PointElement, LineElement, Tooltip, Filler);

const POLL_MS = 30_000;
const NOT_AVAILABLE = "Not available yet";

/** Where a funnel stage leads when clicked. */
const STAGE_TARGET: Record<FunnelStage["key"], string> = {
  INGESTED: "/transactions",
  NORMALIZED: "/transactions",
  MATCHED: "/transactions",
  INVESTIGATED: "/investigations",
  RESOLVED: "/investigations",
  CLOSED: "/review",
};

/** Wireframe 02 names, and order: services that can be checked first. */
const SERVICE_LABEL: Record<number, string> = {
  1: "Ingestion",
  2: "Normalization",
  3: "Matching",
  4: "Investigation",
  5: "Resolution",
  6: "Anomaly",
};
const SERVICE_ORDER = [2, 4, 5, 6, 1, 3];

const HEALTH_LOOK: Record<HealthStatus, { status: "success" | "warning" | "danger" | "info"; dot: string }> = {
  UP: { status: "success", dot: "ov-dot-up" },
  DEGRADED: { status: "warning", dot: "ov-dot-degraded" },
  DOWN: { status: "danger", dot: "ov-dot-down" },
  UNKNOWN: { status: "info", dot: "ov-dot-unknown" },
};

/** A number tile value, or "Not available yet" with the reason underneath. */
function countTile(value: Maybe<number>, subtitle?: string) {
  if (isUnavailable(value)) return { value: NOT_AVAILABLE, subtitle: reasonText(value.reason) };
  return { value: formatCount(value), subtitle };
}

function Funnel({ stages, canOpen }: { stages: FunnelStage[]; canOpen: (path: string) => boolean }) {
  const navigate = useNavigate();
  const max = Math.max(1, ...stages.map((s) => (isUnavailable(s.count) ? 0 : s.count)));
  return (
    <ol className="ov-funnel">
      {stages.map((stage) => {
        const target = STAGE_TARGET[stage.key];
        const clickable = canOpen(target);
        const count = stage.count;
        const barClass = isUnavailable(count)
          ? "ov-funnel-bar-missing bar-fill"
          : "bar-fill";
        const width = isUnavailable(count) ? 100 : Math.max(2, (count / max) * 100);
        return (
          <li key={stage.key}>
            <button
              type="button"
              className="ov-funnel-row"
              disabled={!clickable}
              onClick={() => navigate(target)}
              title={clickable ? `Open ${target.slice(1)}` : undefined}
            >
              <span className="ov-funnel-label">{stage.label}</span>
              <span className="ov-funnel-track">
                <span className={barClass} style={{ width: `${width}%` }} />
              </span>
              <span className="ov-funnel-value">
                {isUnavailable(count) ? (
                  <span className="ov-muted" title={reasonText(count.reason)}>
                    {NOT_AVAILABLE}
                  </span>
                ) : (
                  formatCount(count)
                )}
              </span>
            </button>
          </li>
        );
      })}
    </ol>
  );
}

/** Right-hand text of a health row: the status, or what a fixed row means. */
function healthLabel(s: ServiceHealth): string {
  if (s.status === "UNKNOWN" && s.reason === "NO_HEALTH_ENDPOINT") return "No health endpoint";
  return s.status.charAt(0) + s.status.slice(1).toLowerCase();
}

function HealthList({ services }: { services: ServiceHealth[] }) {
  const ordered = [...services].sort((a, b) => SERVICE_ORDER.indexOf(a.phase) - SERVICE_ORDER.indexOf(b.phase));
  return (
    <ul className="ov-health">
      {ordered.map((s) => (
        <li key={s.phase}>
          <span className={`ov-dot ${HEALTH_LOOK[s.status].dot}`} aria-hidden="true" />
          <span className="ov-health-name">
            {SERVICE_LABEL[s.phase] ?? s.name} (Phase {s.phase})
          </span>
          <StatusText status={HEALTH_LOOK[s.status].status}>{healthLabel(s)}</StatusText>
          {s.reason && s.reason !== "NO_HEALTH_ENDPOINT" && (
            <span className="ov-health-reason">{reasonText(s.reason)}</span>
          )}
        </li>
      ))}
    </ul>
  );
}

function PerDayChart({ overview }: { overview: OverviewResponse }) {
  const perDay = overview.transactionsPerDay;
  if (isUnavailable(perDay)) return <EmptyState title={NOT_AVAILABLE} message={reasonText(perDay.reason)} />;
  if (perDay.length === 0) return <EmptyState title="No transactions yet" message="Phase 2 hasn't written any rows." />;
  return (
    <div className="ov-chart">
      <Line
        data={{
          labels: perDay.map((d) => formatDay(d.day)),
          datasets: [
            {
              label: "Transactions",
              data: perDay.map((d) => d.count),
              borderColor: chartColors.series,
              backgroundColor: chartColors.seriesFill,
              fill: true,
              tension: 0, // straight lines: a curve would suggest values between the days that don't exist
              borderWidth: 2,
              pointRadius: 4,
              pointHoverRadius: 6,
              pointBackgroundColor: chartColors.series,
            },
          ],
        }}
        options={{
          responsive: true,
          maintainAspectRatio: false,
          plugins: { legend: { display: false } },
          interaction: { mode: "index", intersect: false },
          scales: { x: { grid: { display: false } }, y: { beginAtZero: true, border: { display: false }, ticks: { precision: 0 } } },
        }}
      />
    </div>
  );
}

type Level = "ok" | "warning" | "danger" | "muted";

interface CheckRow {
  label: string;
  value: string;
  level: Level;
  title?: string;
  to?: string;
}

/** Wireframe 02 "Attention needed": a fixed list of checks, each with its value; green when fine. */
function attentionRows(o: OverviewResponse, services: ServiceHealth[], anomalies: AnomaliesSummary | null): CheckRow[] {
  const countRow = (label: string, value: Maybe<number>, badLevel: Level, to: string): CheckRow =>
    isUnavailable(value)
      ? { label, value: NOT_AVAILABLE, level: "muted", title: reasonText(value.reason), to }
      : { label, value: formatCount(value), level: value > 0 ? badLevel : "ok", to };

  const backlog = o.deliveryBacklog;
  const waiting: CheckRow = isUnavailable(backlog)
    ? { label: "Cases waiting for delivery", value: NOT_AVAILABLE, level: "muted", title: reasonText(backlog.reason) }
    : { label: "Cases waiting for delivery", value: formatCount(backlog.count), level: backlog.count > 0 ? "warning" : "ok", to: "/investigations" };
  const oldest: CheckRow = isUnavailable(backlog)
    ? { label: "Oldest delivery waiting", value: NOT_AVAILABLE, level: "muted", title: reasonText(backlog.reason) }
    : backlog.oldestAgeSeconds == null
      ? { label: "Oldest delivery waiting", value: "None", level: "ok" }
      : { label: "Oldest delivery waiting", value: formatAge(backlog.oldestAgeSeconds), level: "warning", to: "/investigations" };

  // Phase 2 reports its dead-letter guard in its health body (guard_tripped).
  const phase2 = services.find((s) => s.phase === 2);
  const details = phase2?.details as { guard_tripped?: unknown } | null | undefined;
  const guard: CheckRow =
    details && typeof details.guard_tripped === "boolean"
      ? { label: "Normalization guard tripped", value: details.guard_tripped ? "Yes" : "No", level: details.guard_tripped ? "danger" : "ok" }
      : { label: "Normalization guard tripped", value: "Unknown", level: "muted", title: phase2 ? reasonText(phase2.reason) || "Phase 2 didn't report it" : undefined };

  const flagged: CheckRow = anomalies
    ? countRow("Flagged anomalies", isUnavailable(anomalies.anomalies) ? anomalies.anomalies : anomalies.anomalies.flagged, "warning", "/investigations")
    : { label: "Flagged anomalies", value: "Unknown", level: "muted", to: "/investigations" };

  return [
    countRow("Unmapped statuses (UNKNOWN)", o.unmappedStatuses, "warning", "/transactions"),
    waiting,
    oldest,
    countRow("Failed investigations (24 h)", o.failedLast24h, "danger", "/investigations"),
    flagged,
    guard,
  ];
}

function AttentionList({ rows, canOpen }: { rows: CheckRow[]; canOpen: (path: string) => boolean }) {
  return (
    <ul className="ov-attention">
      {rows.map((row) => (
        <li key={row.label}>
          {row.to && canOpen(row.to) ? <Link to={row.to}>{row.label}</Link> : <span>{row.label}</span>}
          <span className={`ov-check-value ov-check-${row.level}`} title={row.title}>
            {row.value}
          </span>
        </li>
      ))}
    </ul>
  );
}

function LiveCounters() {
  const [counters, setCounters] = useState<RuntimeCounters | null>(null);
  const [error, setError] = useState<string | null>(null);

  const load = () => {
    setError(null);
    fetchRuntimeCounters()
      .then(setCounters)
      .catch((e: unknown) => setError(e instanceof Error ? e.message : "Request failed"));
  };

  const block = (title: string, scopeNote: string, entry: RuntimeCounters["phase2"] | undefined) => (
    <div className="ov-counters-block">
      <h4>
        {title} <span className="ov-muted">({scopeNote})</span>
      </h4>
      {entry === undefined ? null : isUnavailable(entry) ? (
        <p className="ov-muted">{reasonText(entry.reason)}</p>
      ) : (
        <table className="ov-counters-table">
          <tbody>
            {Object.entries(entry.metrics).map(([k, v]) => (
              <tr key={k}>
                <th>{k}</th>
                <td>{typeof v === "object" ? JSON.stringify(v) : String(v)}</td>
              </tr>
            ))}
          </tbody>
        </table>
      )}
    </div>
  );

  return (
    <details className="ov-counters" onToggle={(e) => (e.currentTarget.open && counters === null ? load() : undefined)}>
      <summary>Live counters (since last restart) - Admin</summary>
      <div className="ov-counters-actions">
        <button type="button" className="button ghost" onClick={load}>
          Reload counters
        </button>
        {error && <span className="ov-error">{error}</span>}
      </div>
      <div className="ov-counters-grid">
        {block("Phase 2 normalization", "in memory, reset on restart", counters?.phase2)}
        {block("Phase 4 ai-service", "mostly from its database", counters?.phase4)}
      </div>
    </details>
  );
}

function OverviewBody({ onRefresh }: { onRefresh: () => void }) {
  const { role } = useAuth();
  // The fetch functions are module constants, so they are stable for usePolling.
  const overview = usePolling(fetchOverview, POLL_MS);
  const funnel = usePolling(fetchFunnel, POLL_MS);
  const health = usePolling(fetchHealth, POLL_MS);
  const anomalies = usePolling(fetchAnomaliesSummary, POLL_MS);

  const canOpen = (path: string) =>
    navigationItems.some((item) => item.path === path && item.allowedRoles.includes(role));

  const o = overview.data;
  const services = health.data?.services ?? [];

  const rate = o?.agentResolutionRate;
  const cases = o?.casesBySourcePhase;
  const casesTotal = cases && !isUnavailable(cases) ? cases.reduce((sum, c) => sum + c.count, 0) : null;
  const resultsTotal =
    o && !isUnavailable(o.resultsByStatus) ? o.resultsByStatus.reduce((sum, r) => sum + r.count, 0) : null;

  return (
    <div className="ov-page">
      <div className="page-header">
        <h1>Overview &amp; system health</h1>
        <div className="header-actions">
          <button type="button" className="button primary" onClick={onRefresh}>
            Refresh
          </button>
          {o && <span className="ov-muted">Updated {formatIstTime(o.generatedAt)} IST</span>}
        </div>
      </div>

      {overview.error && !o && <EmptyState title="Can't load the overview" message={overview.error} />}

      {o && (
        <section className="kpi-strip" aria-label="Key numbers">
          <KpiTile title="Events ingested" {...countTile(o.eventsIngested, "Phase 1 raw events")} />
          <KpiTile
            title="Canonical rows"
            {...countTile(
              o.canonicalRows,
              isUnavailable(o.unmappedStatuses) ? undefined : `${formatCount(o.unmappedStatuses)} with unmapped status`,
            )}
          />
          <KpiTile
            title="Match rate"
            value={isUnavailable(o.matchRate) ? NOT_AVAILABLE : formatRate(o.matchRate)}
            subtitle={isUnavailable(o.matchRate) ? reasonText(o.matchRate.reason) : "Of all canonical rows"}
          />
          <KpiTile
            title="Cases investigated"
            value={cases === undefined || isUnavailable(cases) ? NOT_AVAILABLE : formatCount(casesTotal ?? 0)}
            subtitle={
              cases !== undefined && isUnavailable(cases)
                ? reasonText(cases.reason)
                : cases?.map((c) => `${c.key.replace("_", " ")}: ${formatCount(c.count)}`).join(", ") || "none yet"
            }
          />
          <KpiTile
            title="Agent resolution rate"
            value={rate === undefined || isUnavailable(rate) ? NOT_AVAILABLE : formatRate(rate)}
            subtitle={
              rate !== undefined && isUnavailable(rate)
                ? reasonText(rate.reason)
                : resultsTotal !== null
                  ? `resolved of ${formatCount(resultsTotal)} results`
                  : undefined
            }
          />
        </section>
      )}

      <div className="ov-grid">
        <ChartCard title="Pipeline funnel" subtitle="Counts per stage. Click a stage to open its page.">
          {funnel.data ? (
            <Funnel stages={funnel.data.stages} canOpen={canOpen} />
          ) : (
            <p className="ov-muted">{funnel.error ?? "Loading..."}</p>
          )}
        </ChartCard>

        <ChartCard
          title="Service health"
          subtitle={`Auto-refresh 30 s${services.length > 0 ? `, checked ${formatIstTime(services[0].checkedAt)} IST` : ""}`}
        >
          {health.data ? <HealthList services={services} /> : <p className="ov-muted">{health.error ?? "Loading..."}</p>}
        </ChartCard>

        <ChartCard title="Transactions per day" subtitle="Business time (event_timestamp), IST">
          {o ? <PerDayChart overview={o} /> : <p className="ov-muted">{overview.error ?? "Loading..."}</p>}
        </ChartCard>

        <ChartCard title="Attention needed" subtitle="Click to open">
          {o ? (
            <AttentionList rows={attentionRows(o, services, anomalies.data)} canOpen={canOpen} />
          ) : (
            <p className="ov-muted">{overview.error ?? "Loading..."}</p>
          )}
        </ChartCard>
      </div>

      {role === "ADMIN" && <LiveCounters />}
    </div>
  );
}

export default function Overview() {
  // Refresh = mount the body again, which restarts its polling with an immediate load.
  const [refreshKey, setRefreshKey] = useState(0);
  return <OverviewBody key={refreshKey} onRefresh={() => setRefreshKey((k) => k + 1)} />;
}
