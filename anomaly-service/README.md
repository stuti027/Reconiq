# Anomaly Service

The local FastAPI service scores canonical PaySim feature inputs using the
Isolation Forest artifact at `../models/iforest_paysim_v1.joblib`. It loads the
calibration and threshold from `../benchmarks/results/paysim_eval.json` at
startup and verifies they match the model artifact.

The caller supplies `amount`, `velocity_10_steps`, `amount_zscore_10_steps`,
and `type`. The service expands `type` into the five training-time one-hot
features. Velocity and z-score are the canonical rolling features calculated
by the upstream transaction pipeline.

Run from the repository root after installing the requirements:

```powershell
..\.venv-bench\Scripts\python.exe -m pip install -r anomaly-service\requirements.txt
..\.venv-bench\Scripts\python.exe -m uvicorn app.main:app --app-dir anomaly-service --host 127.0.0.1 --port 8001
```

`GET /health` reports model readiness and the escalation threshold. `POST
/score` accepts a JSON object such as:

```json
{
  "amount": 12.5,
  "velocity_10_steps": 1,
  "amount_zscore_10_steps": 0,
  "type": "PAYMENT"
}
```

Scores at or above `0.7` are marked anomalous and escalated.
