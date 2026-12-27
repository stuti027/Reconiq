# ReconIQ Anomaly Service

## Overview

The ReconIQ Anomaly Service provides transaction anomaly analysis using PaySim data and a FastAPI-based scoring and storage API.

The service supports:

- PaySim data preprocessing and validation.
- Transaction feature engineering using rolling account-level history.
- DBSCAN clustering.
- Cluster analysis and transaction pattern detection.
- Model evaluation using classification metrics.
- MLflow experiment tracking.
- PostgreSQL anomaly result storage and retrieval.
- Isolation Forest scoring through the FastAPI API when the trained model artifacts are available.

## Technology Stack

- Python
- FastAPI
- Pandas and NumPy
- Scikit-learn
- DBSCAN
- MLflow
- SQLAlchemy
- PostgreSQL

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
│       └── V1__create_anomaly_results.sql
├── tests/
│   ├── test_api.py
│   └── test_anomaly_storage.py
├── results/
├── run_pipeline.py
└── requirements.txt
```

## Setup

Run these commands from the repository root:

```powershell
.\.venv\Scripts\Activate.ps1
pip install -r anomaly-service\requirements.txt
```

Ensure PostgreSQL is running and the root `.env` file contains the required database configuration.

## PaySim Analysis Pipeline

Run from the `anomaly-service` directory:

```powershell
python run_pipeline.py --sample-size 10000
```

Optional parameters:

- `--sample-size`: Number of transactions to process.
- `--chunksize`: Number of rows loaded per chunk.
- `--eps`: DBSCAN neighborhood radius.
- `--min-samples`: Minimum DBSCAN cluster size.
- `--output`: Output directory.

The pipeline generates:

- `engineered_features.csv`
- `cluster_analysis.csv`
- `pattern_results.csv`
- `pipeline_summary.json`

Results are also logged to MLflow.

## MLflow

Start the MLflow UI from the repository root:

```powershell
mlflow ui --backend-store-uri sqlite:///mlflow.db
```

Open:

```text
http://127.0.0.1:5000
```

## FastAPI Service

Run from the repository root:

```powershell
python -m uvicorn app.main:app --app-dir anomaly-service --host 127.0.0.1 --port 8001
```

The API loads the Isolation Forest model and evaluation artifacts at startup:

- `models/iforest_paysim_v1.joblib`
- `benchmarks/results/paysim_eval.json`

These artifacts must be available for the scoring service to start successfully.

### API Endpoints

| Method | Endpoint | Description |
|---|---|---|
| GET | `/health` | Service and model health |
| POST | `/score` | Score a transaction |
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

Scores at or above `0.7` are marked anomalous and escalated.

## PostgreSQL Storage

Anomaly results are stored in:

```text
anomaly_detection.anomaly_results
```

Each result contains:

- Event ID
- Anomaly score
- Anomaly classification
- Detection method
- Pattern codes
- Model version
- Creation timestamp

The event ID references an existing canonical transaction.

The PaySim research pipeline currently exports results to files and MLflow. It does not directly store PaySim transaction IDs as ReconIQ canonical event IDs.

## Testing

Run the storage and API tests from the `anomaly-service` directory:

```powershell
python -m unittest tests.test_anomaly_storage -v
```

The storage tests use a mock scorer and a real PostgreSQL connection. The trained Isolation Forest artifacts are required for tests that initialize the real scorer.

## Notes

- PaySim is the dataset used for the research and analysis pipeline.
- DBSCAN noise points and heuristic patterns indicate suspicious behaviour, not confirmed fraud.
- The current pattern detection rules are heuristic-based.
- The production scoring API requires the trained Isolation Forest artifacts.
- PostgreSQL storage is intended for actual ReconIQ canonical transaction event IDs.