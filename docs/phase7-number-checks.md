# Phase 7 number checks (part 7.8)

Run on **14 Dec 2026** with `docs/phase7-number-checks.ps1`: for each v1 metric, the SQL is run by hand through the
read-only role in psql, the same number is read from the dashboard API, and the two are compared.

**Data:** the dev database (`backend/reporting-service/dev`): the 197 sample events and the 5 seeded cases.
**Result: 25 of 25 match.**

Limits, stated plainly:
- The canonical rows in the dev database come from SQL that follows Phase 2's rules, not from Phase 2's running code,
  and the 5 cases are hand-made. A run on the live pipeline (Phases 1, 2, 4 started together) is still to do; the
  same script works there by pointing `-Container` at the team Postgres and `-Api` at the running service.
- Time-based values depend on when the database was created: "Failed in last 24 h" is 0 here because the dev
  database was seeded on 30 Nov; the hand SQL gives the same 0.
- Page 4 (Review Queue) and Page 5 (Audit) have no numbers from this database: Phase 5 has no list endpoint yet, and
  the audit trail lives in governance-service.

Re-run (PowerShell, from the repo root, with the dev database and the service running):

```

powershell -ExecutionPolicy Bypass -File docs\phase7-number-checks.ps1 -Api http://localhost:8095
```

| Page | Metric | Hand SQL | Expected (SQL) | Dashboard API | Result |
|---|---|---|---|---|---|
| P1 | Events ingested | `SELECT count(*) FROM ingestion.raw_transaction_events` | 197 | 197 | PASS |
| P1 | Canonical rows | `SELECT count(*) FROM normalization.canonical_transactions` | 197 | 197 | PASS |
| P1 | Unmapped statuses | `SELECT count(*) FROM normalization.canonical_transactions WHERE canonical_status = 'UNKNOWN'` | 0 | 0 | PASS |
| P1 | Cases from Phase 3 | `SELECT count(*) FROM investigation.cases WHERE source_phase = 'PHASE_3'` | 4 | 4 | PASS |
| P1 | Cases from Phase 6 | `SELECT count(*) FROM investigation.cases WHERE source_phase = 'PHASE_6'` | 1 | 1 | PASS |
| P1 | RESOLVED results | `SELECT count(*) FROM investigation.cases WHERE result->>'status' = 'RESOLVED'` | 2 | 2 | PASS |
| P1 | Agent resolution rate | `SELECT round(count(*) FILTER (WHERE result->>'status' = 'RESOLVED')::numeric / count(*), 4) FROM investigation.cases WHERE result IS NOT NULL` | 0.5000 | 0.5 | PASS |
| P1 | Delivery backlog | `SELECT count(*) FROM investigation.cases WHERE status = 'AWAITING_DELIVERY'` | 1 | 1 | PASS |
| P1 | Failed in last 24 h | `SELECT count(*) FROM investigation.cases WHERE result->>'status' = 'FAILED' AND finished_at > now() - interval '24 hours'` | 0 | 0 | PASS |
| P1 | Transactions on 20 Aug (IST) | `SELECT count(*) FROM normalization.canonical_transactions WHERE (event_timestamp AT TIME ZONE 'Asia/Kolkata')::date = '2026-08-20'` | 141 | 141 | PASS |
| P1 | Funnel: investigated | `SELECT count(*) FROM investigation.cases` | 5 | 5 | PASS |
| P1 | Funnel: resolved by agent | `SELECT count(*) FROM investigation.cases WHERE result->>'status' = 'RESOLVED'` | 2 | 2 | PASS |
| P2 | BANK events | `SELECT count(*) FROM normalization.canonical_transactions WHERE source = 'BANK'` | 91 | 91 | PASS |
| P2 | PAYMENT_GATEWAY events | `SELECT count(*) FROM normalization.canonical_transactions WHERE source = 'PAYMENT_GATEWAY'` | 106 | 106 | PASS |
| P2 | COMPLETED | `SELECT count(*) FROM normalization.canonical_transactions WHERE canonical_status = 'COMPLETED'` | 196 | 196 | PASS |
| P2 | INR total | `SELECT sum(amount_value) FROM normalization.canonical_transactions WHERE amount_currency = 'INR' AND amount_value IS NOT NULL` | 1318161.98 | 1318161.98 | PASS |
| P2 | USD total | `SELECT sum(amount_value) FROM normalization.canonical_transactions WHERE amount_currency = 'USD' AND amount_value IS NOT NULL` | 100.00 | 100.00 | PASS |
| P2 | Rows without amount | `SELECT count(*) FROM normalization.canonical_transactions WHERE amount_value IS NULL OR amount_currency IS NULL` | 1 | 1 | PASS |
| P2 | Top merchant count | `SELECT count(*) FROM normalization.canonical_transactions GROUP BY merchant_id ORDER BY count(*) DESC, merchant_id LIMIT 1` | 24 | 24 | PASS |
| P2 | Latency median (s) | `SELECT round(percentile_cont(0.5) WITHIN GROUP (ORDER BY extract(epoch FROM c.processed_at - r.ingested_at))::numeric, 3) FROM normalization.canonical_transactions c JOIN ingestion.raw_transaction_events r USING (event_id)` | 2.000 | 2.0 | PASS |
| P2 | Latency max (s) | `SELECT round(max(extract(epoch FROM c.processed_at - r.ingested_at)), 3) FROM normalization.canonical_transactions c JOIN ingestion.raw_transaction_events r USING (event_id)` | 4.000 | 4.0 | PASS |
| P2 | BANK + INR on 20 Aug (IST) | `SELECT count(*) FROM normalization.canonical_transactions WHERE source = 'BANK' AND amount_currency = 'INR' AND event_timestamp >= '2026-08-19T18:30:00Z' AND event_timestamp < '2026-08-20T18:30:00Z'` | 70 | 70 | PASS |
| P2 | evt_gw_curr_001 amount | `SELECT amount_value || ' ' || amount_currency FROM normalization.canonical_transactions WHERE event_id = 'evt_gw_curr_001'` | 100.00 USD | 100.00 USD | PASS |
| P3 | Cases DELIVERED (B's page) | `SELECT count(*) FROM investigation.cases WHERE status = 'DELIVERED'` | 3 | 3 | PASS |
| P3 | Past cases stored (B's page) | `SELECT count(*) FROM investigation.past_cases` | 0 | 0 | PASS |

25 of 25 match.

