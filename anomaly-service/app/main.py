from __future__ import annotations

from contextlib import asynccontextmanager
from pathlib import Path
from typing import Literal

from fastapi import FastAPI, Request
from pydantic import BaseModel, Field

from app.scorer import AnomalyScorer, THRESHOLD, TransactionType


ROOT = Path(__file__).resolve().parents[2]
MODEL_PATH = ROOT / "models" / "iforest_paysim_v1.joblib"
EVALUATION_PATH = ROOT / "benchmarks" / "results" / "paysim_eval.json"


class ScoreRequest(BaseModel):
    amount: float = Field(ge=0)
    velocity_10_steps: int = Field(ge=1)
    amount_zscore_10_steps: float = Field(ge=-20, le=20)
    type: TransactionType


class ThresholdMetadata(BaseModel):
    field: Literal["anomaly_score"] = "anomaly_score"
    operator: Literal[">="] = ">="
    value: float


class ScoreReason(BaseModel):
    code: Literal["ANOMALY_THRESHOLD_MET", "BELOW_ANOMALY_THRESHOLD"]
    message: str


class ScoreResponse(BaseModel):
    anomaly_score: float
    is_anomaly: bool
    escalate: bool
    reason: ScoreReason
    threshold: ThresholdMetadata


@asynccontextmanager
async def lifespan(app: FastAPI):
    app.state.scorer = AnomalyScorer(MODEL_PATH, EVALUATION_PATH)
    yield


app = FastAPI(title="ReconIQ Anomaly Service", lifespan=lifespan)


@app.get("/health")
def health(request: Request) -> dict[str, object]:
    scorer = request.app.state.scorer
    return {
        "status": "UP",
        "model_load_status": "loaded",
        "threshold": scorer.threshold,
    }


@app.post("/score", response_model=ScoreResponse)
def score(payload: ScoreRequest, request: Request) -> ScoreResponse:
    scorer: AnomalyScorer = request.app.state.scorer
    anomaly_score = scorer.score(
        amount=payload.amount,
        velocity_10_steps=payload.velocity_10_steps,
        amount_zscore_10_steps=payload.amount_zscore_10_steps,
        transaction_type=payload.type,
    )
    is_anomaly = anomaly_score >= scorer.threshold
    return ScoreResponse(
        anomaly_score=anomaly_score,
        is_anomaly=is_anomaly,
        escalate=is_anomaly,
        reason=ScoreReason(
            code="ANOMALY_THRESHOLD_MET" if is_anomaly else "BELOW_ANOMALY_THRESHOLD",
            message=(
                "Anomaly score meets or exceeds the escalation threshold"
                if is_anomaly
                else "Anomaly score is below the escalation threshold"
            ),
        ),
        threshold=ThresholdMetadata(value=scorer.threshold),
    )
