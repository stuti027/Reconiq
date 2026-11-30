// Page 1: Overview & Health (part 7.1.3). Data: contract 2.2-2.5.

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
import {
  formatAge,
  formatCount,
  formatDay,
  formatIstTime,
  formatRate,
} from "../contract/display";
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

const HEALTH_LOOK: Record<HealthStatus, { status: "success" | "warning" | "danger" | "info"; dot: string }> = {
  UP: { status: "success", dot: "ov-dot-up" },
  DEGRADED: { status: "warning", dot: "ov-dot-degraded" },
  DOWN: { status: "danger", dot: "ov-dot-down" },
  UNKNOWN: { status: "info", dot: "ov-dot-unknown" },
  NOT_BUILT: { status: "info", dot: "ov-dot-unknown" },
};

/** A number tile value, or "Not available yet" with the reason underneath. */
function countTile(value: Maybe<number>, subtitle?: string) {
  if (isUnavailable(value)) return { value: NOT_AVAILABLE, subtitle: reasonText(value.reason) };
  return { value: formatCount(value), subtitle };
}

interface Attention {
  level: "danger" | "warning";
  text: string;
  to?: string;
}

/** Things worth a look, worst first. Built only from values that are available. */
function needsAttention(overview: OverviewResponse | null, services: ServiceHealth[]): Attention[] {
  const items: Attention[] = [];
  for (const s of services) {
    if (s.status === "DOWN") {
      items.push({ level: "danger", text: `Phase ${s.phase} (${s.name}) is down: ${reasonText(s.reason) || "no reason given"}` });
    } else if (s.status === "DEGRADED") {
      items.push({ level: "warning", text: `Phase ${s.phase} (${s.name}) is degraded${s.reason ? `: ${s.reason}` : ""}` });
    }
  }
  if (overview) {
    const failed = overview.failedLast24h;
    if (!isUnavailable(failed) && failed > 0) {
      items.push({ level: "danger", text: `${formatCount(failed)} investigation(s) failed in the last 24 h`, to: "/investigations" });
    }
    const backlog = overview.deliveryBacklog;
    if (!isUnavailable(backlog) && backlog.count > 0) {
      const age = backlog.oldestAgeSeconds == null ? "" : `, oldest ${formatAge(backlog.oldestAgeSeconds)}`;
      items.push({ level: "warning", text: `${formatCount(backlog.count)} result(s) waiting to be delivered to Phase 5${age}`, to: "/investigations" });
    }
    const unmapped = overview.unmappedStatuses;
    if (!isUnavailable(unmapped) && unmapped > 0) {
      items.push({ level: "warning", text: `${formatCount(unmapped)} transaction(s) with an unmapped status (UNKNOWN)`, to: "/transactions" });
    }
  }
  return items.sort((a, b) => (a.level === b.level ? 0 : a.level === "danger" ? -1 : 1));
}

function Funnel({ stages, canOpen }: { stages: FunnelStage[]; canOpen: (path: string) => boolean }) {
  const navigate = useNavigate();
  const max = Math.max(1, ...stages.map((s) => (isUnavailable(s.count) ? 0 : s.count)));
  return (
    <ol className="ov-funnel">
      {stages.map((stage) => {
        const target = STAGE_TARGET[stage.key];
        const clickable = canOpen(target);
        const unavailable = isUnavailable(stage.count);
        const width = unavailable ? 100 : Math.max(2, (stage.count as number) / max * 100);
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
                <span
                  className={unavailable ? "ov-funnel-bar ov-funnel-bar-missing" : "ov-funnel-bar"}
                  style={{ width: `${width}%` }}
                />
              </span>
              <span className="ov-funnel-value">
                {isUnavailable(stage.count) ? (
                  <span className="ov-muted" title={reasonText(stage.count.reason)}>{NOT_AVAILABLE}</span>
                ) : (
                  formatCount(stage.count)
                )}
              </span>
            </button>
          </li>
        );
      })}
    </ol>
  );
}

function HealthList({ services }: { services: ServiceHealth[] }) {
  return (
    <ul className="ov-health">
      {services.map((s) => (
        <li key={s.phase}>
          <span className={`ov-dot ${HEALTH_LOOK[s.status].dot}`} aria-hidden="true" />
          <span className="ov-health-name">
            Phase {s.phase} <span className="ov-muted">{s.name}</span>
          </span>
          <StatusText status={HEALTH_LOOK[s.status].status}>{s.status.replace("_", " ")}</StatusText>
          {s.reason && <span className="ov-health-reason">{reasonText(s.reason)}</span>}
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
              borderColor: "#1565C0",
              backgroundColor: "rgba(21, 101, 192, 0.12)",
              fill: true,
              tension: 0, // straight lines: a curve would suggest values between the days that don't exist
              pointRadius: 4,
            },
          ],
        }}
        options={{
          responsive: true,
          maintainAspectRatio: false,
          plugins: { legend: { display: false } },
          scales: { y: { beginAtZero: true, ticks: { precision: 0 } } },
        }}
      />
    </div>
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
        <button type="button" onClick={load}>Reload counters</button>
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

  const canOpen = (path: string) =>
    navigationItems.some((item) => item.path === path && item.allowedRoles.includes(role));

  const o = overview.data;
  const services = health.data?.services ?? [];
  const attention = needsAttention(o, services);

  const rate = o?.agentResolutionRate;
  const backlog = o?.deliveryBacklog;
  const resultsTotal =
    o && !isUnavailable(o.resultsByStatus) ? o.resultsByStatus.reduce((sum, r) => sum + r.count, 0) : null;

  return (
    <div className="ov-page">
      <div className="ov-header">
        <div>
          <h1>Overview &amp; Health</h1>
          <p>
            Pipeline totals, agent results and service health.
            {o && <> Updated {formatIstTime(o.generatedAt)} IST.</>} Refreshes every 30 s.
          </p>
        </div>
        <button type="button" className="ov-refresh" onClick={onRefresh}>
          Refresh
        </button>
      </div>

      {overview.error && !o && <EmptyState title="Can't load the overview" message={overview.error} />}

      {o && (
        <section className="ov-kpis" aria-label="Key numbers">
          <KpiTile title="Events ingested" {...countTile(o.eventsIngested, "Phase 1 raw events")} />
          <KpiTile
            title="Normalized rows"
            {...countTile(
              o.canonicalRows,
              isUnavailable(o.unmappedStatuses) ? undefined : `${formatCount(o.unmappedStatuses)} with unmapped status`,
            )}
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
          <KpiTile
            title="Delivery backlog"
            value={backlog === undefined || isUnavailable(backlog) ? NOT_AVAILABLE : formatCount(backlog.count)}
            subtitle={
              backlog !== undefined && isUnavailable(backlog)
                ? reasonText(backlog.reason)
                : backlog && backlog.oldestAgeSeconds != null
                  ? `oldest waiting ${formatAge(backlog.oldestAgeSeconds)}`
                  : "results waiting for Phase 5"
            }
          />
          <KpiTile
            title="Match rate"
            value={isUnavailable(o.matchRate) ? NOT_AVAILABLE : formatRate(o.matchRate)}
            subtitle={isUnavailable(o.matchRate) ? reasonText(o.matchRate.reason) : "Phase 3"}
          />
        </section>
      )}

      <div className="ov-grid">
        <ChartCard title="Pipeline funnel" subtitle="Click a stage to open its page. Dashed = not available yet.">
          {funnel.data ? (
            <Funnel stages={funnel.data.stages} canOpen={canOpen} />
          ) : (
            <p className="ov-muted">{funnel.error ?? "Loading..."}</p>
          )}
        </ChartCard>

        <ChartCard
          title="Service health"
          subtitle={services.length > 0 ? `Checked ${formatIstTime(services[0].checkedAt)} IST` : undefined}
        >
          {health.data ? <HealthList services={services} /> : <p className="ov-muted">{health.error ?? "Loading..."}</p>}
        </ChartCard>

        <ChartCard title="Transactions per day" subtitle="Business time (event time), IST">
          {o ? <PerDayChart overview={o} /> : <p className="ov-muted">{overview.error ?? "Loading..."}</p>}
        </ChartCard>

        <ChartCard title="Needs attention">
          {attention.length === 0 ? (
            <p className="ov-muted">Nothing needs attention.</p>
          ) : (
            <ul className="ov-attention">
              {attention.map((item) => (
                <li key={item.text}>
                  <StatusText status={item.level}>{item.level === "danger" ? "Act" : "Check"}</StatusText>
                  {item.to && canOpen(item.to) ? <Link to={item.to}>{item.text}</Link> : <span>{item.text}</span>}
                </li>
              ))}
            </ul>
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
