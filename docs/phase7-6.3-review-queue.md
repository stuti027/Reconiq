# Phase 7.6.3 — Review Queue placeholders and switch-on

Page 4 stays on placeholders until Phase 5 stores cases and lists them. This file records what is already built, why the live queue is unavailable, and what has to exist before the dashboard leaves mock data. It does not add a Phase 5 route, table, or field.

## Update, 21 Dec 2026 (part 7.9): Phase 5 is on `main`

Phase 5 was merged into `main` on 17 Dec and `main` was merged into `phase_7`. Two of the blockers below are gone:

- **Durable store:** cases, case transaction ids and workflow history are Postgres tables in the `resolution` schema (Flyway `V1__create_resolution_tables.sql`, JPA adapters).
- **List endpoint:** `GET /api/v1/cases` returns every case as `{caseId, state, transactionIds, discrepancyAmount, anomalyScore}`. It has no `state` filter, no paging, no `currency`, no `reason` and no timestamp.

Reporting-service now uses it, without asking Phase 5 for anything new:

- `PHASE5_LIST_PATH` defaults to `/api/v1/cases`. The `?state=` parameter is still sent; Phase 5 ignores it.
- `ReviewService.queue` keeps only cases whose `state` equals `PHASE5_LIST_STATE` (`PENDING_REVIEW`), then pages them as before. A body that is already paged (`items` + `total`) is still trusted as filtered.
- The waiting time comes from Phase 5's history for each pending case: the latest transition into `PENDING_REVIEW` (`transitionedAt`) becomes `pendingSince` and `waitingSeconds`. If that history call fails, the age stays unknown and the queue still loads.
- `currency` and `reason` are still not sent by Phase 5, so the page shows the amount without a currency and no reason. Nothing is invented.

The sections below describe the state before this update and remain as the record of what was missing.

## What is already implemented

The Review page (`frontend/src/pages/Review.tsx`) and the reporting-service proxy (`backend/reporting-service`, package `com.reconiq.reporting.review`) are in place from parts 7.5.1 and 7.5.2.

- `GET /api/reporting/review/queue?page&size` calls Phase 5, then pages and enriches the result.
- `GET /api/reporting/review/{caseId}/history` and `POST .../approve|reject|reopen` proxy the single-case routes Phase 5 already has.
- The proxy target is already `GET {PHASE5_URL}{PHASE5_LIST_PATH}?state={PHASE5_LIST_STATE}`.
- Defaults, in `backend/reporting-service/src/main/resources/application.yml`: `PHASE5_URL=http://127.0.0.1:8085`, `PHASE5_LIST_PATH=/api/v1/workflows`, `PHASE5_LIST_STATE=PENDING_REVIEW`.
- A blank list path, or an upstream **404**, **405**, or **501**, becomes `{ "available": false, "reason": "PHASE5_LIST_MISSING" }`. The page shows **Not available yet** on every KPI and does not render a case table. Those tiles are not zeros.
- `VITE_REVIEW_SOURCE=api` uses that proxy. Any other value, including unset, uses `frontend/src/contract/reviewMock.ts`. The mock is still the development and demonstration source. Do not delete it until a real list has been verified.
- Auto-resolve limits on the page (`10.00` and `0.75`) are the read-only STP defaults from Phase 5's `application.properties`. They are not counts and they are not editable.

Contract 1.3 forbids replacing a missing value with `0` or `null`. The queue follows that rule.

## Why the real queue is unavailable

Checked on `origin/phase_5` (`backend/resolution-service`). None of this is changed by Phase 7:

- Cases live in `InMemoryCasePersistenceAdapter`. `CasePersistencePort` can load and save one case by id. There is no workflow table. `resolution-service/pom.xml` has no JPA or Postgres dependency. `docker/postgres/init.sql` creates only the Phase 1 `ingestion` schema.
- `ResolutionWorkflowController` exposes `POST /api/v1/workflows/rca-callback`, `POST /api/v1/workflows/{caseId}/approve`, `POST /api/v1/workflows/{caseId}/reject`, `POST /api/v1/workflows/{caseId}/reopen`, and `GET /api/v1/workflows/{caseId}/history`. There is no collection `GET /api/v1/workflows`, so the proxy's list call is unmapped and comes back as `PHASE5_LIST_MISSING`.
- Nothing filters by `PENDING_REVIEW`. The `state` query parameter is sent by Phase 7 and ignored, because that route does not exist.
- `CaseSnapshot` is `caseId`, `state`, `transactionIds`, `discrepancyAmount`, `anomalyScore`. It has no `currency`, no stored review `reason`, and no waiting timestamp. The word `currency` does not appear in the Phase 5 resolution source. `reason` and `transitionedAt` exist on a single case's `TransitionRecord` history, and `reason` is also on the RCA callback result. Neither is a list of waiting cases.
- `docker-compose.yml` does not start `resolution-service`. `docker-compose.phase7.yml` already sets `PHASE5_URL=http://resolution-service:8085`, and no compose service has that name. Phase 5 also has no Dockerfile for this service; its README runs it with Maven on port **8085**.

Do not point `PHASE5_LIST_PATH` at a different URL to hide this. The configured path is the planned collection. Changing it would pretend the integration is done.

## What Phase 5 must implement before activation

These are requirements for a future Phase 5 change. They are not implemented, and this part does not add them.

1. A durable case store that survives process restart, replacing the in-memory map for review cases.
2. A list endpoint the existing proxy can call without a new Phase 7 path: `GET /api/v1/workflows?state=PENDING_REVIEW`.
3. That call must return only cases in `PENDING_REVIEW` when `state` is set. Phase 7 does not filter the state again.
4. Each case object must include:
   - `caseId`
   - `state`
   - `discrepancyAmount`
   - `currency`
   - `reason` (the review reason, such as a currency mismatch)
   - one waiting timestamp the proxy already understands: `waitingSince`, `pendingSince`, `createdAt`, `receivedAt`, `updatedAt`, or `transitionedAt`, as an ISO-8601 UTC instant
5. Pagination and a total count, in the reporting list shape from contract 1.5:

```json
{ "items": [], "page": 0, "size": 25, "total": 0 }
```

`page` starts at 0. `total` is the full pending-review count, not the size of the current page. An empty store is a real page with `total: 0`, which is different from `PHASE5_LIST_MISSING`.

`rootCause` and `citedEvidence` are filled by the reporting investigation store when the case id matches. Phase 5 does not have to send them.

## How the existing proxy parses a list

`Phase5HttpClient.listPendingReview` GETs the configured path and appends `state`. `ReviewService.queue` then:

- Reads a JSON array, or an object whose array is under `items`, `content`, `cases`, or `workflows`. Anything else is **502**.
- If the object has both `items` and `total`, it treats the body as already paged and keeps `page`, `size`, and `total` from Phase 5. Otherwise it sorts by the first parseable timestamp above (oldest first, missing timestamps last) and slices with the dashboard's `page` and `size`.
- Copies the case fields through. It builds `discrepancy: { value, currency }` only when both `discrepancyAmount` and `currency` are present. A missing currency stays missing; the UI shows an em dash rather than inventing one.
- Sets `waitingSeconds` from the timestamp fields above, measured to the proxy's current time. It does not invent a wait when none of those fields parse.
- Sets `rootCause` and `citedEvidence` from `investigation.cases` when that case exists there, or `null` when it does not.

Approve, reject, and reopen bodies stay as they are today. The reviewer is added by reporting-service from the signed-in user and is not part of the dashboard request.

## KPI values

| Tile | From the pending list, once it exists | Still needs more from Phase 5 |
|---|---|---|
| Waiting | `total` on the paged list. `0` only when Phase 5 actually returns `total: 0`. | — |
| Oldest waiting | `waitingSeconds` on the oldest returned item, which the proxy can compute from a waiting timestamp. If the page has no parseable timestamp, the tile stays `NO_DATA_YET`. | — |
| Auto-resolved | Cannot be derived from a pending-review page. | A count of `AUTO_RESOLVED` cases. No such endpoint or query exists. API mode keeps `{ "available": false, "reason": "PHASE5_NOT_PERSISTED" }`. |
| Approved / Rejected | Cannot be derived from a pending-review page. | Counts of `APPROVED` and `REJECTED`. API mode keeps `PHASE5_NOT_PERSISTED` for both. |

While the list is missing, all four tiles use `PHASE5_LIST_MISSING`. The mock supplies its own counts only when `VITE_REVIEW_SOURCE` is not `api`. Those numbers are not Phase 5 data.

The state enum already contains `AUTO_RESOLVED`, `APPROVED`, and `REJECTED`. That does not make the counts available.

## Switch the dashboard from mock to api

`frontend/src/contract/review.ts` reads the flag at **build** time:

```
VITE_REVIEW_SOURCE=api
```

Local Vite: set that in `frontend/.env.development` and restart `npm run dev`. The gitignored file currently sets `mock`.

The production image does not pass `VITE_REVIEW_SOURCE` (`frontend/DockerFile` only bakes `VITE_API_URL`, `VITE_AUTH_MODE`, and `VITE_AUDIT_SOURCE`). An unset flag stays on the mock. After the list is verified, add the build argument, defaulting to `mock` until the cutover, and pass `VITE_REVIEW_SOURCE=api` from `docker-compose.phase7.yml` for the `dashboard` service. Rebuilding the image is required; changing the variable on a running container does nothing.

Leave mock mode in place until that verification. API mode against today's Phase 5 is the unavailable state, which is the correct placeholder.

## Remove the mock only after the live list is verified

Future edits, not part of this change:

- Delete `frontend/src/contract/reviewMock.ts`.
- In `frontend/src/contract/review.ts`, drop `REVIEW_SOURCE`, the mock imports, and the mock branches in `fetchReviewQueue`, `fetchReviewHistory`, `approveReview`, `rejectReview`, `reopenReview`, and `kpisFromQueue`.
- Remove the mock banner in `frontend/src/pages/Review.tsx`.
- Remove `VITE_REVIEW_SOURCE` from `frontend/.env.development`.
- Remove the build argument once the image always calls the API.

Do this only after `GET /api/reporting/review/queue` returns a real page from Phase 5, pending cases show amount, currency, reason, and waiting time without invented values, and a missing list still returns `PHASE5_LIST_MISSING` rather than an empty table of zeros.

## Make resolution-service reachable

Future Compose work, after Phase 5 has a runnable service. Not added here, because `origin/phase_5` has no Dockerfile and no workflow database:

- Run `resolution-service` on the `reconiq-net` network with container name `resolution-service`, listening on port **8085**, so the existing `PHASE5_URL` in `docker-compose.phase7.yml` resolves.
- Do not add a second Postgres schema from Phase 7. The workflow store belongs to Phase 5.
- Until that service is on the network, reporting-service's list call fails closed as `PHASE5_LIST_MISSING` when the path 404s, or as a gateway error when the host cannot be reached. Neither path invents cases.
