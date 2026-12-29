# Dev database for reporting-service

A local Postgres (port **55432**) with the team's real table definitions and the sample data, for building and
testing the dashboard without running Phases 1, 2 and 4.

| Init script | What it loads |
|---|---|
| `01-ingestion.sql` | Phase 1's table (`docker/postgres/init.sql`, mounted as is) |
| `02-normalization.sql` | Phase 2's table (its Flyway migration `V1__create_canonical_transactions.sql`, mounted as is) |
| `03-investigation.sql` | Phase 4's tables (copied from ai-service, which creates them on start-up) |
| `04-reporting-readonly.sql` | The read-only role `reconiq_reporting` (`docker/postgres/reporting-readonly.sql`) |
| `05-seed.sql` | `sample-data-file/sample_data.json` into all three, plus 5 hand-made cases |

## Use it (from the repo root)

```
docker compose -f backend/reporting-service/dev/docker-compose.dev-db.yml up -d --wait
```

Run the service against it (PowerShell):

```
$env:REPORTING_DB_URL = "jdbc:postgresql://127.0.0.1:55432/reconiq_db"
java -jar backend/reporting-service/target/reporting-service-0.1.0-SNAPSHOT.jar
```

Run the database tests too (they are skipped without this variable):

```
$env:REPORTING_IT_DB_URL = "jdbc:postgresql://127.0.0.1:55432/reconiq_db"
mvn package
```

Start again from empty (the init scripts only run on an empty volume):

```
docker compose -f backend/reporting-service/dev/docker-compose.dev-db.yml down -v
```

## What the seed contains

- **197 raw events and 197 canonical rows.** Every sample event passes Phase 2's parser rules. All statuses are in
  `status-mapping.csv`, so none is `UNKNOWN`. One event (`evt_bank_miss_001`) has no amount.
- Events per IST day (`event_timestamp`): 20 Aug 141, 21 Aug 19, 22 Aug 13, 23 Aug 24.
- `processed_at` is 1-4 s after `ingested_at`, so normalization latency has known values.
- 5 cases:

| case_id | from | stage | result |
|---|---|---|---|
| `seed-fee-001` | PHASE_3 | DELIVERED | RESOLVED, 1 pass |
| `seed-split-001` | PHASE_3 | DELIVERED | RESOLVED, 2 passes |
| `seed-curr-001` | PHASE_3 | AWAITING_DELIVERY | LOW_CONFIDENCE (Phase 5 answered 503 twice) |
| `seed-anom-001` | PHASE_6 | DELIVERED | FAILED, `LLM_OUTPUT_INVALID`, finished 1 h before seeding |
| `seed-new-001` | PHASE_3 | RECEIVED | none yet |

Case times are relative to when the database was created. After 24 h the FAILED case drops out of
"failed in the last 24 h"; recreate the database (`down -v`, `up`) to reset.

**Limits:** the canonical rows are built by SQL that follows Phase 2's rules, not by Phase 2's code, and the cases
are hand-made. Part 7.8 checks the dashboard against the real pipeline.
