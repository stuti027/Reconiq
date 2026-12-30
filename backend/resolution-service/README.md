# Resolution Service — Phase 5

The resolution service accepts Phase 4 investigation results, applies the straight-through processing (STP) rules, records case-state transitions, and provides supervisor review operations.

## Workflow finite state machine

```mermaid
stateDiagram-v2
    [*] --> OPEN
    [*] --> INVESTIGATING
    OPEN --> INVESTIGATING
    OPEN --> PENDING_REVIEW
    INVESTIGATING --> AUTO_RESOLVED: RESOLVED and within STP limits
    INVESTIGATING --> PENDING_REVIEW: LOW_CONFIDENCE, FAILED, or outside limits
    AUTO_RESOLVED --> CLOSED
    PENDING_REVIEW --> APPROVED: supervisor approve
    APPROVED --> CLOSED
    PENDING_REVIEW --> REJECTED: supervisor reject
    REJECTED --> CLOSED: closeImmediately
    REJECTED --> INVESTIGATING: reopen
```

The Phase 4 callback starts an `OPEN` case's investigation before applying the result. Repeated callbacks for a case already past `OPEN`/`INVESTIGATING` are acknowledged without adding transitions, making Phase 4's at-least-once delivery safe to retry.

### STP thresholds

The rule engine auto-resolves only `RESOLVED` results with cited evidence when both the canonical discrepancy amount and the case anomaly score are within their configured limits, and all transaction records of the case report the same final status (all `COMPLETED` or all `FAILED`). A payment the gateway completed and the bank failed goes to a reviewer, even when the amounts are equal. Other outcomes go to `PENDING_REVIEW`.

| Property | Default | Meaning |
| --- | ---: | --- |
| `reconiq.stp.max-auto-resolve-amount` | `10.00` | Maximum discrepancy amount for automatic resolution |
| `reconiq.stp.max-anomaly-score` | `0.70` | Scores at or above this value require manual review |

Set these Spring properties in `application.properties`, environment-backed
configuration, or command-line arguments to override the defaults. Automatic
resolution requires the anomaly score to be strictly below the configured
limit, matching the anomaly service's inclusive `>= 0.7` escalation threshold.

Cases may provide `anomalyFeatures` (`amount`, `velocity_10_steps`,
`amount_zscore_10_steps`, and `type`) when created. The resolution service posts these features to `ANOMALY_SERVICE_URL` (default `http://localhost:8001`; in Docker `http://anomaly-service:8001`) and stores the returned score. If the service is unavailable or returns an invalid score, the case is assigned `1.0` so it requires manual review. Existing requests with an explicit `anomalyScore` remain supported and do not call the anomaly service.

## HTTP API

All routes are rooted at `/api/v1/workflows`:

| Method | Endpoint | Purpose |
| --- | --- | --- |
| `POST` | `/rca-callback` | Receive a Phase 4 investigation result and process the workflow |
| `POST` | `/{caseId}/approve` | Approve a pending case with a reviewer, action, and optional notes |
| `POST` | `/{caseId}/reject` | Reject a pending case; `closeImmediately` determines whether it also closes |
| `POST` | `/{caseId}/reopen` | Move a rejected case back to `INVESTIGATING` and have Phase 4 investigate it again |
| `GET` | `/{caseId}/history` | Return the current snapshot and chronological transition audit entries |

The callback uses the Phase 4 `InvestigationResult` JSON contract
(`schema_version`, `case_id`, `source_phase`, `transaction_ids`, `status`,
`root_cause`, evidence references, failure details, attempts, model, and
timestamp). For example:

```json
{
  "schema_version": 1,
  "case_id": "case-123",
  "source_phase": "PHASE_3",
  "transaction_ids": ["TXN-1"],
  "status": "RESOLVED",
  "root_cause": "Duplicate transaction",
  "cited_evidence": [{"kind": "transaction", "ref_id": "TXN-1"}],
  "examined_evidence": [{"kind": "transaction", "ref_id": "TXN-1"}],
  "failure_reason": null,
  "attempts": 1,
  "model": "investigator",
  "investigated_at": "2026-11-21T20:00:00Z"
}
```

## Sending cases to Phase 4

Creating a case also saves what Phase 4 is to investigate, in `resolution.investigation_requests`, in the same
transaction. The request is then sent to `INVESTIGATION_SERVICE_URL` in the background, so creating a case does not wait
for Phase 4. If Phase 4 is down or answers with an error, the case stays `OPEN` and is sent again every 15 seconds
(`reconiq.investigation-service.retry-interval-ms`) until Phase 4 accepts it. Phase 4 recognises a case it already has.

Reopening a rejected case saves a new request with a higher `reopen_count` and the case's current IDs, amount and score.
Phase 4 then drops its old answer and investigates again, and its result goes through the rule engine like the first one.

Cases that were `OPEN` before this table existed are sent once more after the upgrade. So are cases that had
been reopened and were left `INVESTIGATING`.

## Which IDs a case holds

| ID | Meaning | Unique |
| --- | --- | --- |
| `event_id` | One record from one source. Primary key of `normalization.canonical_transactions` | Yes |
| `transaction_id` | The transaction a source reports. Gateway and bank records can share it | No |
| `caseId` | One investigation. Phase 3 derives it from its event IDs | Yes |

A case's `transactionIds` hold `event_id`s, both from Phase 3 and from Phase 6. Cases Phase 3 opened before it sent
event IDs hold `transaction_id`s. This service and Phase 4 accept both. An ID that is the transaction ID of some rows and
the event ID of another is ambiguous and is not used.

If the amount cannot be confirmed from the transaction records, the case goes to `PENDING_REVIEW`. That is usual for
Phase 3 cases with a record on one side only.

## Phase 4 callback configuration

Phase 4 posts completed results to the URL in `PHASE5_RESULT_URL`. Point it at
this service's callback endpoint; for a local service on the default port:

```dotenv
PHASE5_RESULT_URL=http://localhost:8085/api/v1/workflows/rca-callback
```

This setting belongs to Phase 4's environment (see `ai-service/.env.example`).
The resolution service listens on port `8085` by default.

## Persistence ports and Person B's JPA adapters

The workflow depends on these domain ports in `com.reconiq.resolution.port`:

* `CasePersistencePort` loads the case snapshot by case ID and saves each new
  state. Person B's JPA adapter should implement it by mapping the case entity
  to/from `CaseSnapshot` and delegating lookup/save to the case repository.
* `ResolutionHistoryPort` appends `TransitionRecord` entries and fetches them
  by case ID. Its JPA adapter should persist each transition in the history
  repository and return the case's entries for chronological history responses.
* `InvestigationRequestPort` keeps requests to Phase 4 until they are accepted.
* `CanonicalStatusPort` tells whether the case's canonical transactions agree on
  a final status. The same adapter implements it.
* `CanonicalAmountPort` looks up the canonical discrepancy amount for a list
  of transaction IDs. Its JPA adapter should query the canonical transaction
  repository and return the computed discrepancy as `Optional<BigDecimal>`.

These are adapter contracts: the service calls the ports rather than JPA
repositories directly. In the current service source, conditional in-memory
fallback adapters are provided for case and history storage; the in-memory
amount adapter intentionally has no seeded data. When Person B supplies JPA
adapter beans for all ports, Spring's `@ConditionalOnMissingBean`
fallback configuration allows those beans to replace the in-memory defaults.

## Docker

`docker-compose.phase8.yml` in the repository root builds and runs this service with the team stack; its header lists
the command and the settings.

This service has no authentication: whoever reaches it can approve, change, or delete cases, and `reviewerId` is
accepted as sent. Its port is therefore not published. Reviews go through reporting-service, which allows only
signed-in reviewers and sends their verified name. Do not expose port `8085` beyond the local machine.

## Tests

Run the service test suite from this directory:

```powershell
mvn test
```

`ResolutionWorkflowIntegrationTest` boots the Spring application and sends
HTTP requests through MockMvc. It covers low-amount auto-resolution and
duplicate-callback idempotency, supervisor approval with complete transition
history, and rejection followed by reopening for investigation.
