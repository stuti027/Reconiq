# Part 7.8: number checks. For each v1 metric, runs the SQL by hand (read-only role, in psql) and asks the API for
# the same number, then prints a Markdown table with PASS/FAIL.
#
# Needs: the dev database (backend/reporting-service/dev, container reporting-dev-db) and reporting-service
# answering at $Api against it. Run from the repo root in PowerShell:
#   powershell -ExecutionPolicy Bypass -File docs\phase7-number-checks.ps1 -Api http://localhost:8095
param([string]$Api = "http://localhost:8095", [string]$Container = "reporting-dev-db")

function Sql([string]$query) {
    $out = docker exec -e PGPASSWORD=reporting_readonly_dev $Container psql -h 127.0.0.1 -U reconiq_reporting -d reconiq_db -tA -c $query
    return ($out | Out-String).Trim()
}
function Get-Api([string]$path) { return Invoke-RestMethod -Uri "$Api$path" -TimeoutSec 10 }

$overview = Get-Api "/api/reporting/overview"
$funnel = Get-Api "/api/reporting/funnel"
$stats = Get-Api "/api/reporting/transactions/stats"
$filtered = Get-Api "/api/reporting/transactions?source=BANK&currency=INR&from=2026-08-19T18:30:00Z&to=2026-08-20T18:30:00Z&size=1"
$detail = Get-Api "/api/reporting/transactions/evt_gw_curr_001"
$inv = Get-Api "/api/reporting/investigations/stats"
$match = Get-Api "/api/reporting/reconciliation/summary"
$anomalies = (Get-Api "/api/reporting/anomalies/stats").anomalies

function Stage($key) { return ($funnel.stages | Where-Object { $_.key -eq $key }).count }
function KeyCount($list, $key) { return ($list | Where-Object { $_.key -eq $key }).count }

# Latest Phase 3 result per event, and latest Phase 6 result per event.
$latestMatch = "(SELECT DISTINCT ON (e) e, status FROM (SELECT gateway_event_id AS e, status, matched_at, match_id FROM reconciliation.match_results UNION ALL SELECT bank_event_id, status, matched_at, match_id FROM reconciliation.match_results) x WHERE e IS NOT NULL ORDER BY e, matched_at DESC, match_id DESC) m"
$latestAnomaly = "(SELECT DISTINCT ON (event_id) * FROM anomaly_detection.anomaly_results ORDER BY event_id, created_at DESC, anomaly_id DESC) a"

$checks = @(
    @("P1", "Events ingested", "SELECT count(*) FROM ingestion.raw_transaction_events", $overview.eventsIngested),
    @("P1", "Canonical rows", "SELECT count(*) FROM normalization.canonical_transactions", $overview.canonicalRows),
    @("P1", "Unmapped statuses", "SELECT count(*) FROM normalization.canonical_transactions WHERE canonical_status = 'UNKNOWN'", $overview.unmappedStatuses),
    @("P1", "Cases from Phase 3", "SELECT count(*) FROM investigation.cases WHERE source_phase = 'PHASE_3'", (KeyCount $overview.casesBySourcePhase "PHASE_3")),
    @("P1", "Cases from Phase 6", "SELECT count(*) FROM investigation.cases WHERE source_phase = 'PHASE_6'", (KeyCount $overview.casesBySourcePhase "PHASE_6")),
    @("P1", "RESOLVED results", "SELECT count(*) FROM investigation.cases WHERE result->>'status' = 'RESOLVED'", (KeyCount $overview.resultsByStatus "RESOLVED")),
    @("P1", "Agent resolution rate", "SELECT round(count(*) FILTER (WHERE result->>'status' = 'RESOLVED')::numeric / count(*), 4) FROM investigation.cases WHERE result IS NOT NULL", $overview.agentResolutionRate),
    @("P1", "Delivery backlog", "SELECT count(*) FROM investigation.cases WHERE status = 'AWAITING_DELIVERY'", $overview.deliveryBacklog.count),
    @("P1", "Failed in last 24 h", "SELECT count(*) FROM investigation.cases WHERE result->>'status' = 'FAILED' AND finished_at > now() - interval '24 hours'", $overview.failedLast24h),
    @("P1", "Transactions on 20 Aug (IST)", "SELECT count(*) FROM normalization.canonical_transactions WHERE (event_timestamp AT TIME ZONE 'Asia/Kolkata')::date = '2026-08-20'", (($overview.transactionsPerDay | Where-Object { $_.day -eq "2026-08-20" }).count)),
    @("P1", "Funnel: investigated", "SELECT count(*) FROM investigation.cases", (Stage "INVESTIGATED")),
    @("P1", "Funnel: resolved by agent", "SELECT count(*) FROM investigation.cases WHERE result->>'status' = 'RESOLVED'", (Stage "RESOLVED")),
    @("P2", "BANK events", "SELECT count(*) FROM normalization.canonical_transactions WHERE source = 'BANK'", (KeyCount $stats.bySource "BANK")),
    @("P2", "PAYMENT_GATEWAY events", "SELECT count(*) FROM normalization.canonical_transactions WHERE source = 'PAYMENT_GATEWAY'", (KeyCount $stats.bySource "PAYMENT_GATEWAY")),
    @("P2", "COMPLETED", "SELECT count(*) FROM normalization.canonical_transactions WHERE canonical_status = 'COMPLETED'", (KeyCount $stats.byCanonicalStatus "COMPLETED")),
    @("P2", "INR total", "SELECT sum(amount_value) FROM normalization.canonical_transactions WHERE amount_currency = 'INR' AND amount_value IS NOT NULL", (($stats.amountByCurrency | Where-Object { $_.currency -eq "INR" }).total.value)),
    @("P2", "USD total", "SELECT sum(amount_value) FROM normalization.canonical_transactions WHERE amount_currency = 'USD' AND amount_value IS NOT NULL", (($stats.amountByCurrency | Where-Object { $_.currency -eq "USD" }).total.value)),
    @("P2", "Rows without amount", "SELECT count(*) FROM normalization.canonical_transactions WHERE amount_value IS NULL OR amount_currency IS NULL", $stats.withoutAmount),
    @("P2", "Top merchant count", "SELECT count(*) FROM normalization.canonical_transactions GROUP BY merchant_id ORDER BY count(*) DESC, merchant_id LIMIT 1", $stats.topMerchants[0].count),
    @("P2", "Latency median (s)", "SELECT round(percentile_cont(0.5) WITHIN GROUP (ORDER BY extract(epoch FROM c.processed_at - r.ingested_at))::numeric, 3) FROM normalization.canonical_transactions c JOIN ingestion.raw_transaction_events r USING (event_id)", $stats.normalizationLatency.medianSeconds),
    @("P2", "Latency max (s)", "SELECT round(max(extract(epoch FROM c.processed_at - r.ingested_at)), 3) FROM normalization.canonical_transactions c JOIN ingestion.raw_transaction_events r USING (event_id)", $stats.normalizationLatency.maxSeconds),
    @("P2", "BANK + INR on 20 Aug (IST)", "SELECT count(*) FROM normalization.canonical_transactions WHERE source = 'BANK' AND amount_currency = 'INR' AND event_timestamp >= '2026-08-19T18:30:00Z' AND event_timestamp < '2026-08-20T18:30:00Z'", $filtered.total),
    @("P2", "Transactions with a match result", "SELECT count(*) FROM $latestMatch", $match.withResult),
    @("P2", "Unmatched", "SELECT count(*) FROM $latestMatch WHERE status = 'UNMATCHED'", (KeyCount $match.byStatus "UNMATCHED")),
    @("P1", "Match rate", "SELECT round(count(*) FILTER (WHERE status LIKE 'MATCHED%')::numeric / (SELECT count(*) FROM normalization.canonical_transactions), 4) FROM $latestMatch", $overview.matchRate),
    @("P1", "Funnel: matched", "SELECT count(*) FROM $latestMatch WHERE status LIKE 'MATCHED%'", (Stage "MATCHED")),
    @("Anomalies", "Scored", "SELECT count(DISTINCT event_id) FROM anomaly_detection.anomaly_results", $anomalies.scored),
    @("Anomalies", "Flagged", "SELECT count(*) FROM $latestAnomaly WHERE is_anomaly", $anomalies.flagged),
    @("Anomalies", "Flagged by a pattern", "SELECT count(*) FROM $latestAnomaly WHERE is_anomaly AND pattern_score > 0", $anomalies.flaggedByPattern),
    @("Anomalies", "Anomaly rate", "SELECT round(avg(is_anomaly::int), 4) FROM $latestAnomaly", $anomalies.anomalyRate),
    @("P2", "evt_gw_curr_001 amount", "SELECT amount_value || ' ' || amount_currency FROM normalization.canonical_transactions WHERE event_id = 'evt_gw_curr_001'", ($detail.canonical.amount.value + " " + $detail.canonical.amount.currency)),
    @("P3", "Cases DELIVERED (B's page)", "SELECT count(*) FROM investigation.cases WHERE status = 'DELIVERED'", (KeyCount $inv.byStage "DELIVERED")),
    @("P3", "Past cases stored (B's page)", "SELECT count(*) FROM investigation.past_cases", $inv.pastCasesStored)
)

"| Page | Metric | Hand SQL | Expected (SQL) | Dashboard API | Result |"
"|---|---|---|---|---|---|"
$fail = 0
foreach ($c in $checks) {
    $expected = Sql $c[2]
    $actual = "$($c[3])"
    $same = $false
    $a = 0.0; $b = 0.0
    if ([double]::TryParse($expected, [ref]$a) -and [double]::TryParse($actual, [ref]$b)) { $same = [math]::Abs($a - $b) -lt 0.0005 } else { $same = $expected -eq $actual }
    if (-not $same) { $fail++ }
    "| $($c[0]) | $($c[1]) | ``$($c[2])`` | $expected | $actual | $(if ($same) {'PASS'} else {'FAIL'}) |"
}
""
"$($checks.Count - $fail) of $($checks.Count) match."
