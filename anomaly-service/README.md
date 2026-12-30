# ReconIQ Anomaly Service (Phase 6)

## Overview

The ReconIQ Anomaly Service provides transaction anomaly analysis using PaySim data and a FastAPI-based scoring and storage API.

It forms **Phase 6: Anomaly & Pattern Intelligence** of the ReconIQ platform.

The service supports:

- PaySim data preprocessing and validation.
- Transaction feature engineering using rolling account-level history.
- Isolation Forest anomaly scoring.
- DBSCAN clustering.
- Cluster analysis and transaction pattern detection.
- Model evaluation using classification metrics.
- MLflow experiment tracking.
- PostgreSQL anomaly result storage and retrieval.
- Integration with the Resolution Service.
- Automatic investigation handoff to Phase 4 for detected anomalies.

## Technology Stack

- Python
- FastAPI
- Pandas and NumPy
- Scikit-learn
- Isolation Forest
- DBSCAN
- MLflow
- SQLAlchemy
- PostgreSQL
- Spring Boot (Resolution Service)

## Project Structure

```text
anomaly-service/
├── app/
│   ├── main.py
│   ├── preprocessing.py
│   ├── feature_engineering.py
│   ├── clustering.py
│   ├── cluster_analyzer.py
│   ├── pattern_detector.py
│   ├── evaluation.py
│   ├── experiment_tracker.py
│   ├── database.py
│   ├── repository.py
│   └── scorer.py
├── db/
│   └── migration/
│       ├── V1__create_anomaly_results.sql
│       └── V2__add_pattern_score.sql
├── tests/
│   ├── test_api.py
│   └── test_anomaly_storage.py
├── results/
├── run_pipeline.py
└── requirements.txt
```

---

# 1. Prerequisites

Before running Phase 6, ensure the following are installed:

- Python 3.13
- Java 17
- Maven
- Docker Desktop
- PostgreSQL with pgvector
- Git

The following ReconIQ services are required:

| Service | Port | Requirement |
|---|---:|---|
| PostgreSQL | 5432 | Required |
| Anomaly Service | 8001 | Required |
| Resolution Service | 8085 | Required |
| Phase 4 AI Investigation Service | 8000 | Required for investigation handoff |

The Resolution Service is responsible for connecting anomaly detection to case creation and investigation handoff.

---

# 2. Environment Setup

Run the following commands from the ReconIQ repository root.

### Step 1: Activate the Python environment

```powershell
.\.venv\Scripts\Activate.ps1
```

If the environment does not exist:

```powershell
python -m venv .venv
.\.venv\Scripts\Activate.ps1
```

### Step 2: Install dependencies

```powershell
pip install -r anomaly-service\requirements.txt
```

### Step 3: Configure PostgreSQL

Ensure the root `.env` file contains the database configuration:

```env
POSTGRES_HOST=localhost
POSTGRES_PORT=5432
POSTGRES_DB=reconiq_db
POSTGRES_USER=reconiq_user
POSTGRES_PASSWORD=reconiq_password
```

These values must match the PostgreSQL instance used by the other ReconIQ services.

---

# 3. Database Setup

Start PostgreSQL using Docker Compose from the repository root:

```powershell
docker compose up -d
```

If your environment uses the pgvector override, start the project infrastructure with the corresponding Compose files instead.

Check that PostgreSQL is available:

```powershell
docker exec reconiq-postgres-pgvector pg_isready -U reconiq_user -d reconiq_db
```

### Apply database migrations

The anomaly service currently uses manual SQL migrations.

Run these from the `anomaly-service` directory, in order, on a fresh database:

```powershell
Get-Content db\migration\V1__create_anomaly_results.sql | docker exec -i reconiq-postgres-pgvector psql -U reconiq_user -d reconiq_db
```

Then:

```powershell
Get-Content db\migration\V2__add_pattern_score.sql | docker exec -i reconiq-postgres-pgvector psql -U reconiq_user -d reconiq_db
```

V2 adds pattern scoring support and updates the anomaly result schema.

**Important:** Do not reapply migrations to an existing database where these changes have already been applied.

Anomaly results are stored in:

```text
anomaly_detection.anomaly_results
```

The event ID references an existing canonical transaction in:

```text
normalization.canonical_transactions
```

---

# 4. PaySim Analysis Pipeline

The research pipeline processes PaySim transaction data, engineers features, performs clustering, detects patterns, evaluates model performance, and tracks experiments.

Navigate to the anomaly service:

```powershell
cd anomaly-service
```

Run:

```powershell
python run_pipeline.py --sample-size 10000
```

### Optional parameters

| Parameter | Description |
|---|---|
| `--sample-size` | Number of transactions selected for analysis |
| `--chunksize` | Number of rows loaded per chunk |
| `--eps` | DBSCAN neighborhood radius |
| `--min-samples` | Minimum DBSCAN cluster size |
| `--output` | Output directory |

### Generated outputs

```text
engineered_features.csv
cluster_analysis.csv
pattern_results.csv
pipeline_summary.json
```

Results are also logged to MLflow.

### Model artifacts

The trained artifacts must be available for API scoring:

```text
models/
├── iforest_paysim_v1.joblib
├── dbscan_paysim_v1.joblib
└── pattern_thresholds_v1.json

benchmarks/
└── results/
    └── paysim_eval.json
```

The research pipeline and runtime API are separate operations. You do not need to rerun the entire PaySim pipeline every time you start the Phase 6 API, provided the required model artifacts already exist.

---

# 5. MLflow

Start the MLflow UI from the repository root:

```powershell
mlflow ui --backend-store-uri sqlite:///mlflow.db
```

Open:

```text
http://127.0.0.1:5000
```

MLflow tracks model experiments, parameters, evaluation metrics, and pipeline runs.

---

# 6. Run Phase 6: Anomaly Service

This section describes how to start the actual Phase 6 runtime service.

### Step 1: Open a new PowerShell terminal

From the repository root:

```powershell
cd C:\Users\admin\Desktop\Reconiq
```

Activate the environment:

```powershell
.\.venv\Scripts\Activate.ps1
```

### Step 2: Start the FastAPI service

```powershell
python -m uvicorn app.main:app --app-dir anomaly-service --host 127.0.0.1 --port 8001
```

Keep this terminal running.

### Step 3: Verify service health

Open another PowerShell terminal:

```powershell
Invoke-RestMethod -Uri "http://localhost:8001/health" -Method Get
```

Expected health information:

```text
status               : UP
model_load_status    : loaded
isolation_forest     : loaded
dbscan               : loaded
dbscan_feature_count : 10
```

The API loads the Isolation Forest and DBSCAN model artifacts during startup.

---

## Docker

`docker-compose.phase8.yml` in the repository root builds and runs this service with the team stack; its header lists the
command. The port is not published, because the API has no login. Other services reach it at
`http://anomaly-service:8001`. Migrations are applied at start.

The trained models are not in Git or in the image. They are mounted read-only from these folders:

| Files | Folder | Setting to use another folder |
|---|---|---|
| `iforest_paysim_v1.joblib`, `dbscan_paysim_v1.joblib`, `pattern_thresholds_v1.json` | `models/` | `ANOMALY_MODELS_DIR` |
| `paysim_eval.json` | `benchmarks/results/` | `ANOMALY_EVALUATION_DIR` |

To create them, put the PaySim CSV (`PS_20174392719_1491204439457_log.csv`) in `data/paysim/` and run, from the
repository root:

```powershell
python benchmarks/train_paysim.py
cd anomaly-service
python run_pipeline.py --sample-size 10000
```

Train with the same scikit-learn version as the image, which these commands show:

```powershell
docker build -t reconiq-anomaly-check anomaly-service
docker run --rm reconiq-anomaly-check python -c "import sklearn; print(sklearn.__version__)"
```

Loading a model file can run code in it, so mount only files you trained yourself.

If a model is missing, the container logs the reason and keeps trying. Until it is healthy, the Resolution Service gives
every case that needs a score `1.0`, so it waits for a reviewer.

---

# 7. Run the Resolution Service

Phase 6 integrates with the Resolution Service to create resolution cases and forward detected anomalies to Phase 4.

Open a new PowerShell terminal:

```powershell
cd C:\Users\admin\Desktop\Reconiq\backend\resolution-service
```

Start the Spring Boot application:

```powershell
mvn spring-boot:run
```

The service runs on:

```text
http://localhost:8085
```

The following configuration must be present in `backend/resolution-service/src/main/resources/application.properties`:

```properties
reconiq.anomaly-service.url=${ANOMALY_SERVICE_URL:http://localhost:8001}
reconiq.investigation-service.url=${INVESTIGATION_SERVICE_URL:http://localhost:8000}
```

Verify that the Resolution Service is running:

```powershell
Test-NetConnection localhost -Port 8085
```

Expected:

```text
TcpTestSucceeded : True
```

---

# 8. Phase 4 Investigation Handoff

Phase 6 sends detected anomalies to the existing Phase 4 AI Investigation Service.

Phase 4 must be running for this integration.

Open a new PowerShell terminal:

```powershell
cd C:\Users\admin\Desktop\Reconiq\ai-service
```

Start Phase 4 locally:

```powershell
..\.venv\Scripts\python.exe -m uvicorn app.main:app --host 0.0.0.0 --port 8000
```

Verify:

```powershell
Invoke-RestMethod -Uri "http://localhost:8000/health" -Method Get
```

Phase 6 submits investigation requests through:

```text
POST http://localhost:8000/investigate
```

The request contains:

- Case ID
- Source phase (`PHASE_6`)
- Transaction IDs
- Anomaly score
- Pattern score
- Pattern codes
- Detection method
- Model version
- Transaction features

Phase 4 accepts the request and processes it asynchronously using its investigation worker.

A successful handoff does not depend on the investigation being completed immediately. Gemini availability can affect Phase 4's processing and completion.

---

# 9. End-to-End Phase 6 Testing

Ensure the following services are running:

| Service | Port | Status |
|---|---:|---|
| PostgreSQL | 5432 | Running |
| Anomaly Service | 8001 | Running |
| Resolution Service | 8085 | Running |
| Phase 4 AI Service | 8000 | Running for handoff |

### Step 1: Verify anomaly service

```powershell
Invoke-RestMethod http://localhost:8001/health
```

### Step 2: Verify Resolution Service

```powershell
Test-NetConnection localhost -Port 8085
```

### Step 3: Verify Phase 4

```powershell
Invoke-RestMethod http://localhost:8000/health
```

### Step 4: Submit a test case

Use an existing canonical transaction ID.

The following example uses a previously verified transaction:

```powershell
$body = @{
    caseId = "phase6-e2e-test-001"
    transactionIds = @("evt-final-gateway-001")
    discrepancyAmount = 12.50
    anomalyScore = $null
    anomalyFeatures = @{
        eventId = "evt-final-gateway-001"
        amount = 12.50
        velocity_10_steps = 2
        amount_zscore_10_steps = 1.25
        destination_velocity_10_steps = 1
        destination_transaction_count = 5
        type = "TRANSFER"
    }
} | ConvertTo-Json -Depth 5

Invoke-RestMethod `
    -Uri "http://localhost:8085/api/v1/cases" `
    -Method Post `
    -ContentType "application/json" `
    -Body $body
```

Expected response:

```text
caseId            : phase6-e2e-test-001
state             : OPEN
transactionIds    : {evt-final-gateway-001}
discrepancyAmount : 12.5
```

The anomaly features are passed to the anomaly scoring service. The returned anomaly decision determines whether the case is forwarded to Phase 4.

Use a fresh `caseId` for each new end-to-end test.

### Step 5: Verify anomaly persistence

```powershell
Invoke-RestMethod `
    -Uri "http://localhost:8001/anomalies/evt-final-gateway-001" `
    -Method Get
```

Verify:

- `anomaly_score`
- `pattern_score`
- `is_anomaly`
- `detection_method`
- `pattern_codes`
- `model_version`

### Step 6: Verify case creation

```powershell
Invoke-RestMethod `
    -Uri "http://localhost:8085/api/v1/cases/phase6-e2e-test-001" `
    -Method Get
```

### Step 7: Verify Phase 4 handoff

Run:

```powershell
docker exec reconiq-postgres-pgvector psql -U reconiq_user -d reconiq_db -c "SELECT case_id, source_phase, transaction_ids, status, received_at FROM investigation.cases WHERE case_id = 'phase6-e2e-test-001';"
```

Expected source phase:

```text
PHASE_6
```

The case should initially be:

```text
RECEIVED
```

The Phase 4 worker should then pick it up and transition it to:

```text
IN_PROGRESS
```

The final investigation and delivery to Phase 5 are handled by Phase 4.

---

# 10. API Endpoints

| Method | Endpoint | Description |
|---|---|---|
| GET | `/health` | Service and model health |
| POST | `/score` | Score a transaction using Isolation Forest |
| POST | `/score/dbscan` | Evaluate transaction cluster and pattern information |
| POST | `/anomalies` | Store an anomaly result |
| GET | `/anomalies` | Retrieve flagged anomalies |
| GET | `/anomalies/recent` | Retrieve recent results |
| GET | `/anomalies/{event_id}` | Retrieve results for an event |

### Scoring Request

```json
{
  "amount": 12.5,
  "velocity_10_steps": 1,
  "amount_zscore_10_steps": 0,
  "type": "PAYMENT"
}
```

Scores at or above `0.7` are marked anomalous by the Isolation Forest scoring threshold.

DBSCAN and pattern detection contribute additional anomaly signals.

---

# 11. PostgreSQL Storage

Anomaly results are stored in:

```text
anomaly_detection.anomaly_results
```

Each result contains:

- Event ID
- Anomaly score
- Pattern score
- Anomaly classification
- Detection method
- Pattern codes
- Model version
- Creation timestamp

The event ID references an existing canonical transaction.

The PaySim research pipeline currently exports results to files and MLflow. It does not directly store PaySim transaction IDs as ReconIQ canonical event IDs.

---

# 12. Testing

Run the Python tests from the `anomaly-service` directory.

```powershell
python -m unittest discover -s tests -v
```

The tests cover:

- API health and scoring.
- Anomaly storage and retrieval.
- DBSCAN pattern-score persistence.
- Recent anomaly retrieval.

The storage tests use a mock scorer and a real PostgreSQL connection. Tests that initialize the real scorer require the trained Isolation Forest artifacts.

Run the Resolution Service tests separately:

```powershell
cd ..\backend\resolution-service
mvn test
```

---

# 13. Stopping Phase 6

Stop each locally running service using:

```text
Ctrl + C
```

Stop Docker infrastructure from the repository root:

```powershell
docker compose down
```

Do not use `docker compose down -v` unless you intentionally want to remove persistent database volumes.

---

# 14. Notes and Limitations

- PaySim is the dataset used for research and model evaluation.
- DBSCAN noise points and heuristic patterns indicate suspicious behaviour, not confirmed fraud.
- Pattern scores are heuristic scores, not calibrated fraud probabilities.
- Destination velocity and destination transaction history are contextual features.
- The current anomaly API requires trained model artifacts.
- PostgreSQL storage is intended for actual ReconIQ canonical transaction event IDs.
- Phase 6 creates resolution cases and submits detected anomalies to Phase 4.
- Phase 4 handles AI investigation and subsequent delivery to Phase 5.
- A Gemini `503 Service Unavailable` response can delay Phase 4 investigation completion without invalidating a successfully accepted Phase 6 handoff.