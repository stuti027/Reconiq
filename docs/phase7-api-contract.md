# Phase 7 API contract (`reporting-service`)

Version 1, 28 Nov 2026. Frontend (Person B) and backend (Person A) both build against this file.
Change it only by agreement, and bump the version line when you do.

- Base URL: `http://localhost:8095` (env `VITE_API_URL` in the frontend).
- Every Phase 7 path starts with `/api/reporting`.
- All responses are JSON (`Content-Type: application/json`).
- Numbers in the examples are illustrative, except the `evt_gw_curr_001` row (2.7, 2.8), which is the real sample event.

---

## 1. Rules that apply to every endpoint

### 1.1 Money
```json
{ "value": "1051.32", "currency": "INR" }
```
- `value` is a **string** with 2 decimals, never a JSON number (numbers lose precision in JavaScript).
- Amounts in different currencies are **never added together**. Totals are always per currency.
- A row whose source has no amount sends `"amount": null`.

### 1.2 Time
- Instants are ISO-8601 UTC with `Z`: `"2026-08-20T09:48:00Z"`. The UI converts to IST.
- Calendar days (e.g. per-day charts) are IST dates: `"2026-08-20"`.
- Durations are whole seconds as a number: `"medianSeconds": 540`.
- Query filters `from` / `to` are ISO-8601 UTC instants; `from` is inclusive, `to` is exclusive.

### 1.3 Data that doesn't exist yet
A value that can't be computed is replaced by this object, **never by `0` or `null`**:
```json
{ "available": false, "reason": "NO_DATA_YET" }
```
Any field marked `T | Unavailable` below can hold either its normal value or this object.
The frontend checks `value?.available === false`.

| Reason | Meaning |
|---|---|
| `PHASE5_NOT_PERSISTED` | Phase 5 has no database yet |
| `PHASE5_LIST_MISSING` | Phase 5 has no endpoint that lists cases |
| `PHASE6_NOT_BUILT` | Only `anomalies/summary` (3.4) still sends this; Phase 6's real numbers are in 2.12 |
| `NO_DATA_YET` | The source exists but has no rows, so a rate would divide by zero |
| `SERVICE_DOWN` | The service holding the data didn't answer |
| `RAW_EVENT_NOT_FOUND` | Phase 1 has no raw row for this `event_id` (2.8) |
| `SOURCE_NOT_READY` | The table the value comes from doesn't exist yet (each phase creates its table when it first runs), or the read-only role has no access to it. A database set up before Phases 3 and 6 stored results needs `docker/postgres/reporting-readonly.sql` run again |

### 1.4 Counts and rates
- Counts are JSON integers.
- Rates are numbers from 0 to 1 (`0.67`). The UI shows them as percentages.
- Grouped counts are lists, ordered by count (largest first) unless stated otherwise:
  `[{ "key": "BANK", "count": 120 }]`.

### 1.5 Lists with paging
Request: `?page=0&size=25` (page starts at 0; `size` default 25, max 100).
```json
{ "items": [ ... ], "page": 0, "size": 25, "total": 197 }
```

### 1.6 Errors
```json
{ "error": "Unknown sort column: amountt" }
```
| Status | When |
|---|---|
| 400 | Bad query parameter (unknown sort column, bad date, size > 100) |
| 403 | Role not allowed (from part 8.8 on) |
| 404 | The id doesn't exist |
| 409 | Phase 5 says the case was already decided |
| 422 | Phase 5 rejected the input (passed on as its message) |
| 502 | A service this call depends on answered with an error |
| 503 | The table this call needs doesn't exist yet (e.g. Phase 2 hasn't run) |
| 504 | A service this call depends on didn't answer in time |

### 1.7 Who is calling (dev mode)
- With `AUTH_MODE=dev`, the frontend sends `X-Dev-User: <name>|<ROLE>`, e.g. `X-Dev-User: asha|REVIEWER`.
- Roles: `VIEWER`, `REVIEWER`, `ADMIN` (case doesn't matter).
- No header means the user `dev` with role `VIEWER`. A malformed header (no `|`, empty name, unknown role) is 400.
- CORS: the API allows browser calls from `http://localhost:5173` (env `CORS_ALLOWED_ORIGINS`, comma-separated), methods GET/POST, headers `X-Dev-User`, `Authorization`, `Content-Type`.
- From part 7.10 the header is replaced by `Authorization: Bearer <token>`. Endpoints don't change.
- Keycloak mode (`AUTH_MODE=keycloak`): every `/api/reporting/**` call needs a valid token, or it is 401
  (`{"error":"Authentication required"}`). A valid token with too low a role is 403 (`{"error":"Role not allowed"}`).
  `X-Dev-User` is ignored.

---

## 2. Endpoints (Person A)

### 2.1 `GET /api/reporting/ping` (7.0.2)
```json
{ "status": "ok" }
```

### 2.2 `GET /api/reporting/overview` (7.1.1)
```json
{
  "eventsIngested": 197,
  "canonicalRows": 197,
  "unmappedStatuses": 0,
  "casesBySourcePhase": [{ "key": "PHASE_3", "count": 2 }],
  "resultsByStatus": [{ "key": "RESOLVED", "count": 2 }],
  "agentResolutionRate": 1.0,
  "deliveryBacklog": { "count": 0, "oldestAgeSeconds": null },
  "failedLast24h": 0,
  "transactionsPerDay": [{ "day": "2026-08-20", "count": 41 }],
  "matchRate": 0.0812,
  "closedCases": { "available": false, "reason": "PHASE5_NOT_PERSISTED" },
  "generatedAt": "2026-11-28T10:00:00Z"
}
```
| Field | Type | Source |
|---|---|---|
| `eventsIngested` | int | `count(*)` of `ingestion.raw_transaction_events` (through `IngestionSource`) |
| `canonicalRows` | int | `count(*)` of `normalization.canonical_transactions` |
| `unmappedStatuses` | int | canonical rows with `canonical_status = 'UNKNOWN'` |
| `casesBySourcePhase` | list | `investigation.cases` grouped by `source_phase` |
| `resultsByStatus` | list | `result->>'status'` where `result IS NOT NULL` |
| `agentResolutionRate` | number \| Unavailable | RESOLVED ÷ (RESOLVED + LOW_CONFIDENCE + FAILED); `NO_DATA_YET` if no results |
| `deliveryBacklog.count` | int | cases with `status = 'AWAITING_DELIVERY'` |
| `deliveryBacklog.oldestAgeSeconds` | int \| null | `now() - min(finished_at)` of those; `null` when count is 0 |
| `failedLast24h` | int | `result->>'status' = 'FAILED'` and `finished_at > now() - 24 h` |
| `transactionsPerDay` | list of `{day, count}` | by IST day of `event_timestamp`, oldest first |
| `matchRate` | number \| Unavailable | same number as 2.9 (7.6.1) |
| `closedCases` | int \| Unavailable | Phase 5 (7.6.2) |

Every field except `generatedAt` can also be `{ "available": false, "reason": "SOURCE_NOT_READY" }` when its table
doesn't exist yet: Phase 1's table for `eventsIngested`; Phase 2's for `canonicalRows`, `unmappedStatuses` and
`transactionsPerDay`; Phase 4's for the case and result fields. Grouped lists are ordered by count (largest first),
then by key.

### 2.3 `GET /api/reporting/funnel` (7.1.1)
Stages in pipeline order:
```json
{
  "stages": [
    { "key": "INGESTED",     "label": "Ingested",            "count": 197 },
    { "key": "NORMALIZED",   "label": "Canonical",           "count": 197 },
    { "key": "MATCHED",      "label": "Matched",             "count": 16 },
    { "key": "INVESTIGATED", "label": "Investigated",        "count": 2 },
    { "key": "RESOLVED",     "label": "Resolved by agent",   "count": 2 },
    { "key": "CLOSED",       "label": "Closed (Phase 5)",    "count": { "available": false, "reason": "PHASE5_NOT_PERSISTED" } }
  ]
}
```
`count` is `int | Unavailable` (`SOURCE_NOT_READY` too, as in 2.2). The UI draws unavailable stages dashed.
`INVESTIGATED` counts every case in `investigation.cases`; `RESOLVED` counts results with status `RESOLVED`.
`MATCHED` counts transactions whose latest Phase 3 result is `MATCHED` or `MATCHED_WITH_DIFFERENCE`.

### 2.4 `GET /api/reporting/health` (7.1.2)
```json
{
  "services": [
    { "phase": 1, "name": "ingestion",             "status": "UNKNOWN",  "reason": "NO_HEALTH_ENDPOINT", "checkedAt": "2026-11-28T10:00:00Z", "details": null },
    { "phase": 2, "name": "normalization-service", "status": "DEGRADED", "reason": null,                 "checkedAt": "2026-11-28T10:00:00Z", "details": { } },
    { "phase": 3, "name": "reconciliation-service","status": "UNKNOWN",  "reason": "NO_HEALTH_ENDPOINT", "checkedAt": "2026-11-28T10:00:00Z", "details": null },
    { "phase": 4, "name": "ai-service",            "status": "UP",       "reason": null,                 "checkedAt": "2026-11-28T10:00:00Z", "details": { } },
    { "phase": 5, "name": "resolution-service",    "status": "DOWN",     "reason": "TIMEOUT",            "checkedAt": "2026-11-28T10:00:00Z", "details": null },
    { "phase": 6, "name": "anomaly-service",       "status": "UP",       "reason": null,                 "checkedAt": "2026-11-28T10:00:00Z", "details": { } }
  ],
  "cacheSeconds": 10
}
```
- `status`: `UP` | `DEGRADED` | `DOWN` | `UNKNOWN`.
- `reason`:
  - no HTTP answer (`status` is `DOWN`): `TIMEOUT` (nothing within 2 s), `CONNECTION_REFUSED` (nothing listening), `UNREACHABLE` (any other network error);
  - an answer without a readable `status` field: `BAD_RESPONSE` (`UNKNOWN` for a 2xx, `DOWN` otherwise);
  - Phases 1 and 3: `NO_HEALTH_ENDPOINT`;
  - otherwise the service's own `reasons` list joined with `; ` (Phase 4 explains DEGRADED this way), or `null`.
- `status` comes from the body's `status` field (`OUT_OF_SERVICE` counts as `DOWN`), never from the HTTP code alone.
- `details`: the service's own health body, passed through unchanged (Phase 2 `:8090/health`, Phase 4 `:8000/health`, Phase 5 `:8085/actuator/health`, Phase 6 `:8001/health`).
- Phase 2 answers **503 for DEGRADED and DOWN**, and Phase 4 answers 503 for DOWN. The body is read on 503 too, so 503 does not automatically mean `DOWN`.
- This endpoint itself always returns 200, even when every service is down.

### 2.5 `GET /api/reporting/runtime-counters` (7.1.2, Admin only from 8.8)
```json
{
  "phase2": { "scope": "since_restart", "metrics": { } },
  "phase4": { "scope": "mostly_stored", "metrics": { } }
}
```
- `metrics` is that service's `/metrics` body, unchanged.
- If a service doesn't answer, its entry is `{ "available": false, "reason": "SERVICE_DOWN" }`.

### 2.6 `GET /api/reporting/transactions/stats` (7.2.1)
Takes the same filters as 2.7 (`source`, `merchant`, `status`, `currency`, `from`, `to`, `q`, `match`), so the charts and the
table always show the same rows. No paging or sort.
```json
{
  "bySource": [{ "key": "PAYMENT_GATEWAY", "count": 106 }, { "key": "BANK", "count": 91 }],
  "byCanonicalStatus": [{ "key": "COMPLETED", "count": 196 }, { "key": "FAILED", "count": 1 }],
  "amountByCurrency": [
    { "currency": "INR", "count": 195, "total": { "value": "1318161.98", "currency": "INR" } },
    { "currency": "USD", "count": 1,   "total": { "value": "100.00",     "currency": "USD" } }
  ],
  "withoutAmount": 1,
  "topMerchants": [{ "key": "MER002", "count": 24 }],
  "normalizationLatency": { "medianSeconds": 2.0, "maxSeconds": 4.0 }
}
```
(These are the real values for the sample data.)
- `topMerchants`: at most 10, rows without a merchant left out.
- `amountByCurrency`: only rows with both an amount and a currency. `withoutAmount`: the rows left out (no amount or
  no currency).
- `normalizationLatency`: `processed_at - ingested_at` in seconds, **up to 3 decimals** (an exception to rule 1.2,
  because real latencies are often below a second); canonical joined to raw on `event_id`. Unavailable:
  `NO_DATA_YET` if no rows join, `SOURCE_NOT_READY` if Phase 1's table doesn't exist.
- 503 if Phase 2's table doesn't exist yet (also 2.7, 2.8).

### 2.7 `GET /api/reporting/transactions` (7.2.1)
Query (all optional):

| Param | Meaning |
|---|---|
| `source` | `BANK`, `PAYMENT_GATEWAY`, ... (exact; case doesn't matter) |
| `merchant` | `merchant_id` (exact) |
| `status` | `canonical_status`: `COMPLETED`, `FAILED`, `PENDING`, `UNKNOWN` (case doesn't matter; anything else is 400) |
| `currency` | `amount_currency` (exact; case doesn't matter) |
| `from`, `to` | on `event_timestamp`; ISO-8601 instants; `from` must be before `to`, else 400 |
| `q` | text contained in `event_id` or `transaction_id` (case-insensitive; `%` and `_` match literally; max 100 characters) |
| `match` | latest Phase 3 result: `MATCHED`, `MATCHED_WITH_DIFFERENCE`, `UNMATCHED`, `DUPLICATE` (case doesn't matter; anything else is 400). 503 if Phase 3's table isn't there |
| `page`, `size` | see 1.5 |
| `sort` | `<column>,<asc\|desc>`; columns: `eventTimestamp`, `amount`, `merchantId`, `source`, `canonicalStatus`. Default `eventTimestamp,desc`. Rows without a value come last; `event_id` breaks ties. `amount` groups by currency first (alphabetical), then orders by amount within each currency, because amounts in different currencies can't be compared. Anything else is 400. |

Each item:
```json
{
  "eventId": "evt_gw_curr_001",
  "transactionId": "TXN-CURR-001",
  "source": "PAYMENT_GATEWAY",
  "eventTimestamp": "2026-08-23T05:00:00Z",
  "transactionType": "PAYMENT",
  "amount": { "value": "100.00", "currency": "USD" },
  "status": "SUCCESS",
  "canonicalStatus": "COMPLETED",
  "merchantId": "MER003",
  "settlementId": "SET-CURR-001",
  "matchStatus": "UNMATCHED"
}
```
`matchStatus` is the latest Phase 3 result (2.9), `null` if there is none.

### 2.8 `GET /api/reporting/transactions/{eventId}` (7.2.1)
```json
{
  "canonical": {
    "eventId": "evt_gw_curr_001",
    "transactionId": "TXN-CURR-001",
    "source": "PAYMENT_GATEWAY",
    "eventTimestamp": "2026-08-23T05:00:00Z",
    "referenceId": "REF-CURR-001",
    "referenceKey": "REF-CURR-001",
    "transactionType": "PAYMENT",
    "amount": { "value": "100.00", "currency": "USD" },
    "status": "SUCCESS",
    "canonicalStatus": "COMPLETED",
    "merchantId": "MER003",
    "customerId": "CUST1012",
    "settlementId": "SET-CURR-001",
    "description": "...",
    "processedAt": "2026-11-13T16:00:01Z"
  },
  "raw": {
    "eventType": "transaction.created",
    "ingestedAt": "2026-11-13T16:00:00Z",
    "rawPayload": { }
  },
  "matchResults": [
    { "status": "UNMATCHED", "strategy": "CURRENCY", "gatewayEventId": "evt_gw_curr_001", "bankEventId": "evt_bank_curr_001", "matchedAt": "2026-12-29T01:05:00Z" }
  ]
}
```
- `matchResults`: every stored Phase 3 result that names this event, newest first; `[]` if none, `SOURCE_NOT_READY` if
  Phase 3's table isn't there. Split settlements have several.
- The lookup and the raw join are on **`event_id`**, never `transaction_id` (not unique: 81 of 197 sample events share one).
- 404 if there's no canonical row with that `event_id`.
- `raw` is `{ "available": false, "reason": "RAW_EVENT_NOT_FOUND" }` if Phase 1 has no row for it.
- `rawPayload` is Phase 1's `raw_payload` JSON, unchanged.

### 2.9 `GET /api/reporting/reconciliation/summary` (7.2.1, switched on in 7.6.1)
```json
{
  "transactions": 197,
  "withResult": 25,
  "matchRate": 0.0812,
  "byStatus": [{ "key": "MATCHED", "count": 14 }, { "key": "UNMATCHED", "count": 7 }],
  "byStrategy": [{ "key": "MANY_TO_1", "count": 4 }]
}
```
- Phase 3 can store several rows for one event (retries, splits), so each transaction counts once, by its **latest**
  result.
- `matchRate`: `MATCHED` + `MATCHED_WITH_DIFFERENCE`, divided by **all** transactions, with or without a result.
  `NO_DATA_YET` while no result is stored.
- `byStrategy`: matched transactions only.
- The whole answer is `{ "available": false, "reason": "SOURCE_NOT_READY" }` if a table isn't there.

### 2.10 Audit trail: `/api/reporting/audit` (7.3.1, Admin only)
A proxy to Person B's governance-service (Phase 8, `PHASE8_URL`, default `http://127.0.0.1:8092`), so the dashboard
keeps one API origin and governance-service needs no CORS setup. The caller's `Authorization` header is passed on
unchanged, so governance-service checks the real user's token too. Non-admins get 403 here before it is called.

| Endpoint | Passes on to | Returns |
|---|---|---|
| `GET /api/reporting/audit?from&to&eventType&actor&source&page&size` | `GET /api/admin/audit` (only these 7 parameters) | Governance-service's page unchanged (section 4) |
| `POST /api/reporting/audit/verify` | `POST /api/admin/audit/verify` | `{ "checked": 25, "passed": true, "firstFailedId": null }` |
| `GET /api/reporting/audit/summary` | pages through `GET /api/admin/audit` (100 a page, at most 2000 records) | `{ "total": 128, "approvals": 4, "rejections": 1, "countedRecords": 128, "lastOccurredAt": "2026-12-14T05:11:00Z" }` |

- `summary` exists because governance-service has no per-action count. `approvals` / `rejections` count records with
  `action` `APPROVE` / `REJECT` among the newest `countedRecords` (all of them while `total` is at most 2000).
  `lastOccurredAt` is `null` for an empty trail.
- Errors: governance 400 -> 400 with its message; 401 -> 401 "Sign in to see the audit trail"; 403 -> 403; other
  statuses -> 502; not running -> 502; no answer in 5 s -> 504.
- In `AUTH_MODE=dev` there is no token, so governance-service answers 401 until login (7.10) is wired. The page uses a
  mock with the same shapes until then (`VITE_AUDIT_SOURCE=api` switches to this endpoint).

### 2.11 `GET /api/reporting/me` (7.10)
```json
{ "username": "reviewer", "role": "REVIEWER", "authMode": "keycloak" }
```
- The signed-in user and the single role this service enforces for them (`ADMIN` > `REVIEWER` > `VIEWER`).
- Keycloak mode: from the verified token (`preferred_username`, roles claim). No token or a bad one: 401.
  Keycloak's own default roles (`default-roles-reconiq`, `offline_access`) don't count, so a user with none of
  `ADMIN`/`REVIEWER` is a `VIEWER`.
- Dev mode: from `X-Dev-User` (1.7), `authMode` is `dev`.
- The dashboard builds its user chip and menu from this, not from the token itself, so the page and the API always
  agree on the role. It is used instead of governance-service's `GET /api/auth/me` (section 4), which returns no
  username or roles and allows no browser origin.

### 2.12 Anomalies: `/api/reporting/anomalies` (7.6.4, every role)
Reads Phase 6's `anomaly_detection.anomaly_results`. An event can be scored more than once: `stats` and the list use the
**latest** result per event; the detail shows them all.

`GET /api/reporting/anomalies/stats`
```json
{
  "casesFromAnomalies": 1,
  "anomalies": {
    "scored": 19,
    "flagged": 11,
    "anomalyRate": 0.5789,
    "flaggedByPattern": 9,
    "flaggedByScoreOnly": 2,
    "scoreDistribution": [{ "from": 0.7, "to": 0.8, "flagged": 4, "notFlagged": 0 }],
    "byPattern": [{ "key": "HIGH_TRANSACTION_VELOCITY", "count": 5 }],
    "topMerchants": [{ "key": "MER009", "count": 6 }],
    "lastScoredAt": "2026-12-29T03:20:00Z"
  }
}
```
- Phase 6 flags a transaction when its model score is at least 0.7 **or** at least one pattern counts. `anomalyRate` is
  `flagged / scored`.
- `scoreDistribution`: always 10 buckets from 0 to 1; 1.0 is in the last one. Rows without a model score are left out.
- `byPattern`: flagged transactions only; one can have several codes. `topMerchants`: at most 10.
- `casesFromAnomalies`: cases with `source_phase = 'PHASE_6'`, or Unavailable.
- `anomalies` is `NO_DATA_YET` before the first result and `SOURCE_NOT_READY` if a table isn't there.

`GET /api/reporting/anomalies?flagged&pattern&q&page&size`: paged, newest result first. `flagged` is `true` or `false`,
`pattern` is one pattern code, `q` is text contained in the event id, transaction id or merchant. Each item:
```json
{
  "eventId": "evt_anom_large_002",
  "transactionId": "TXN-ANOM-LARGE-002",
  "source": "PAYMENT_GATEWAY",
  "merchantId": "MER010",
  "amount": { "value": "120000.00", "currency": "INR" },
  "eventTimestamp": "2026-08-23T05:00:00Z",
  "anomalyScore": 0.81,
  "patternScore": 2.0,
  "isAnomaly": true,
  "patternCodes": ["UNUSUAL_AMOUNT", "HIGH_TRANSACTION_AMOUNT"],
  "scoredAt": "2026-12-29T03:11:00Z"
}
```
`GET /api/reporting/anomalies/{eventId}`: `{ "transaction": <item above>, "results": [...], "cases": [...] }`.
`results` are newest first and add `anomalyId`, `detectionMethod` and `modelVersion`. `cases` are the Phase 6 cases that
name this event (`caseId`, `status`, `resultStatus`), or Unavailable. 404 if the event was never scored.

The list and the detail answer 503 if a table isn't there.

---

## 3. Endpoints (Person B)

Person B may refine these shapes. Update this file when you do.

### 3.1 `GET /api/reporting/investigations/stats` (7.4.1)
```json
{
  "byStage": [{ "key": "DELIVERED", "count": 2 }],
  "byResult": [{ "key": "RESOLVED", "count": 2 }],
  "failuresByReason": [{ "key": "POISON_CASE", "count": 0 }],
  "endToEnd": { "medianSeconds": 540, "maxSeconds": 610 },
  "pastCasesStored": 2
}
```
- `byStage`: `status` of `investigation.cases` (`RECEIVED`, `IN_PROGRESS`, `AWAITING_DELIVERY`, `DELIVERED`, `FAILED`).
- `endToEnd`: `finished_at - received_at`; Unavailable (`NO_DATA_YET`) if no case has finished.

### 3.2 `GET /api/reporting/investigations?status&result&sourcePhase&page&size` (7.4.1)
Each item:
```json
{
  "caseId": "int-001",
  "sourcePhase": "PHASE_3",
  "status": "DELIVERED",
  "resultStatus": "RESOLVED",
  "attempts": 1,
  "receivedAt": "2026-11-13T15:50:00Z",
  "finishedAt": "2026-11-13T15:59:00Z",
  "deliveredAt": "2026-11-13T15:59:01Z"
}
```
`resultStatus` is `null` while the case has no result.

### 3.3 `GET /api/reporting/investigations/{caseId}` (7.4.1)
```json
{
  "caseId": "int-001",
  "sourcePhase": "PHASE_3",
  "transactionIds": ["TXN-FEE-001"],
  "status": "DELIVERED",
  "result": {
    "status": "RESOLVED",
    "rootCause": "...",
    "citedEvidence":    [{ "kind": "transaction", "refId": "evt_bank_fee_001" }],
    "examinedEvidence": [{ "kind": "transaction", "refId": "evt_bank_fee_001" }, { "kind": "past_case", "refId": "case-07" }],
    "failureReason": null,
    "attempts": 1,
    "model": "gemini-3.8-flash",
    "investigatedAt": "2026-11-13T15:59:00Z"
  },
  "receivedAt": "2026-11-13T15:50:00Z",
  "finishedAt": "2026-11-13T15:59:00Z",
  "deliveredAt": "2026-11-13T15:59:01Z",
  "deliveryAttempts": 1,
  "lastError": null
}
```
- `result` comes from the `result` jsonb (Phase 4's `InvestigationResult`, snake_case there, camelCase here). `null` if there's no result yet.
- `kind` is `transaction` or `past_case`.

### 3.4 `GET /api/reporting/anomalies/summary` (7.4.1)
```json
{
  "casesFromAnomalies": 0,
  "anomalies": { "available": false, "reason": "PHASE6_NOT_BUILT" }
}
```
`casesFromAnomalies` = cases with `source_phase = 'PHASE_6'`. `anomalies` is never filled here; 2.12 has the numbers.

### 3.5 `GET /api/reporting/review/queue?page&size` (7.5.1)
Until Phase 5 has a list endpoint: `{ "available": false, "reason": "PHASE5_LIST_MISSING" }`.
Otherwise a paged list, oldest first. Each item:
```json
{
  "caseId": "int-001",
  "state": "PENDING_REVIEW",
  "discrepancy": { "value": "12.50", "currency": "INR" },
  "reason": "Currency mismatch",
  "waitingSeconds": 3600,
  "rootCause": "...",
  "citedEvidence": [{ "kind": "transaction", "refId": "evt_bank_fee_001" }]
}
```

### 3.6 `GET /api/reporting/review/{caseId}/history` (7.5.1)
Phase 5's `GET /api/v1/workflows/{caseId}/history` body, passed through unchanged.

### 3.7 `POST /api/reporting/review/{caseId}/approve | reject | reopen` (7.5.1, Reviewer only)
Request bodies (the reviewer is **never** in the body; it comes from the logged-in user):
```json
{ "action": "FEE_WRITE_OFF", "notes": "Bank fee confirmed" }
{ "notes": "Evidence doesn't support the root cause", "closeImmediately": false }
{ "reason": "Needs a second look" }
```
- `action`: `FEE_WRITE_OFF`, `LEDGER_ADJUSTMENT`, `RETRY_SETTLEMENT`, `MANUAL_ESCALATION`.
- `notes` is required to reject.
- Response: Phase 5's case snapshot, unchanged.
- Phase 5's 409 becomes `{ "error": "Already decided by someone else" }`; its 422 is passed on.

---

## 4. Phase 8 endpoints (Person B, governance-service on 8092)

| Endpoint | Part | Shape |
|---|---|---|
| `GET /api/auth/me` | 8.3 | Built (14 Dec): `{ "authType", "subject", "issuer" }`. No `username` or `roles`, and no CORS, so the dashboard uses `GET /api/reporting/me` (2.11) instead (21 Dec, 7.10). |
| `GET /api/admin/audit?from&to&eventType&actor&source&page&size` | 8.5 | `{items, page, size, total, totalRecords, totalPages}`, newest first; item `{id, occurredAt, eventType (USER/SYSTEM), actor?, action, source?, details?}` (`?` = may be null). Full rules: `backend/governance-service/README.md`. |
| `POST /api/admin/audit/verify` | 8.6 | `{ "checked": 120, "passed": true, "firstFailedId": null }`: `passed` is a boolean; records checked in ascending id order. |
