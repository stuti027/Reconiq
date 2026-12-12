# Local benchmarks

Install the benchmark-only Python dependencies from the repository root:

```powershell
python -m venv .venv
.\.venv\Scripts\Activate.ps1
python -m pip install -r benchmarks\requirements.txt
```

## Phase 1: Ingestion smoke & idempotency

Run the repeatable 10-pair (20-event) verification against the local ingestion
API and PostgreSQL database:

```powershell
python benchmarks\test_phase1_ingestion.py --base-url http://localhost:8080 --db-dsn postgresql://reconiq_user:reconiq_password@localhost:5432/reconiq_db --limit 10
```

The verifier cleans prior `benchrec-smoke-` rows, ingests each pair once,
replays them immediately, and checks source counts and `event_id` uniqueness
directly in PostgreSQL.

## Phase 3: BenchRec

Start the Phase 1 ingest API, Phase 2 normalization/Kafka pipeline, Phase 3
reconciliation consumer, and PostgreSQL. Reconciliation startup applies the
`reconciliation.match_results` migration. The default database connection is
the local Compose database (`reconiq_user` / `reconiq_password`); override it
with `BENCHMARK_DATABASE_URL` or `--database-url` if needed.

Replay the evaluation set (the checked-in local folder is `data/bench_rec/`):

```powershell
python benchmarks\replay_benchrec.py --base-url http://localhost:8080 --limit 5000 --concurrency 32
```

Run the full data set by omitting `--limit`. To score events already replayed,
use:

```powershell
python benchmarks\replay_benchrec.py --evaluate-only
```

The script sends the Phase 1 nested event envelope and uses
`PAYMENT_GATEWAY` for Side A and `BANK` for Side B. `reference_id` comes from
the source transaction-reference columns; allocation labels are used only as
post-hoc ground truth. PostgreSQL match rows are expanded into individual
event pairs for 1:N and N:1 results. HTTP latency percentiles exclude the
processing settle wait. Results are written to
`benchmarks/results/benchrec_eval.json`.

## Phase 6: PaySim

Train and evaluate the unsupervised model over all local PaySim CSV files:

```powershell
python benchmarks\train_paysim.py
```

The script streams CSV chunks into a temporary memory-mapped feature matrix,
fits on a reproducible sample of up to 500,000 rows, evaluates against
`isFraud` only after fitting, and clusters a type-stratified sample with
DBSCAN. Optional sizing controls are `--chunksize`,
`--train-sample-size`, and `--dbscan-sample-size`. The fitted pipeline is
saved to `models/iforest_paysim_v1.joblib`; metrics are written to
`benchmarks/results/paysim_eval.json`.

The benchmark reports the requested `anomaly_score >= 0.7` operating point.
Phase 5 currently configures a maximum auto-resolution anomaly score of
`0.75` (scores at or below it are within that limit), so `0.7` is not the
checked-in Phase 5 escalation boundary.
