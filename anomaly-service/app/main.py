from __future__ import annotations

from contextlib import asynccontextmanager
from datetime import datetime
from pathlib import Path
from typing import Literal
import pandas as pd
import json

from fastapi import Depends, FastAPI, HTTPException, Query, Request, status
from sqlalchemy.exc import IntegrityError, SQLAlchemyError
from sqlalchemy.orm import Session

from app.database import get_db
from app.repository import AnomalyRepository
from app.scorer import AnomalyScorer, THRESHOLD, TransactionType
from app.clustering import TransactionClusterer
from app.pattern_detector import PatternDetector
from pydantic import BaseModel, Field, model_validator


ROOT = Path(__file__).resolve().parents[2]
MODEL_PATH = ROOT / "models" / "iforest_paysim_v1.joblib"
EVALUATION_PATH = ROOT / "benchmarks" / "results" / "paysim_eval.json"
DBSCAN_MODEL_PATH = ROOT / "models" / "dbscan_paysim_v1.joblib"
PATTERN_THRESHOLD_PATH = ROOT / "models" / "pattern_thresholds_v1.json"


class ScoreRequest(BaseModel):
    amount: float = Field(ge=0)
    velocity_10_steps: int = Field(ge=1)
    amount_zscore_10_steps: float = Field(ge=-20, le=20)
    type: TransactionType

class DBSCANScoreRequest(BaseModel):
    amount: float = Field(ge=0)
    velocity_10_steps: int = Field(ge=1)
    amount_zscore_10_steps: float = Field(ge=-20, le=20)
    destination_velocity_10_steps: int = Field(ge=0)
    destination_transaction_count: int = Field(ge=0)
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



class AnomalyCreateRequest(BaseModel):
    event_id: str = Field(min_length=1)
    anomaly_score: float | None = Field(default=None, ge=0, le=1)
    pattern_score: float | None = Field(default=None, ge=0, le=4)
    is_anomaly: bool
    detection_method: str = Field(min_length=1)
    pattern_codes: list[str] = Field(default_factory=list)
    model_version: str | None = None

    @model_validator(mode="after")
    def validate_scores(self):
        if self.anomaly_score is None and self.pattern_score is None:
            raise ValueError(
                "At least one of anomaly_score or pattern_score must be provided"
            )
        return self


class AnomalyResponse(BaseModel):
    anomaly_id: int
    event_id: str
    anomaly_score: float | None
    pattern_score: float | None
    is_anomaly: bool
    detection_method: str
    pattern_codes: list[str]
    model_version: str | None
    created_at: datetime

    model_config = {"from_attributes": True}


@asynccontextmanager
async def lifespan(app: FastAPI):
    app.state.scorer = AnomalyScorer(MODEL_PATH, EVALUATION_PATH)
    app.state.clusterer = TransactionClusterer.load(DBSCAN_MODEL_PATH)

    with PATTERN_THRESHOLD_PATH.open("r", encoding="utf-8") as file:
        threshold_config = json.load(file)

    app.state.amount_threshold = float(
        threshold_config["amount_threshold"]
    )

    app.state.pattern_model_version = threshold_config["model_version"]

    yield


app = FastAPI(title="ReconIQ Anomaly Service", lifespan=lifespan)


@app.get("/health")
def health(request: Request) -> dict[str, object]:
    scorer = request.app.state.scorer
    return {
        "status": "UP",
        "model_load_status": "loaded",
        "isolation_forest": "loaded",
        "dbscan": "loaded",
        "dbscan_feature_count": len(
            request.app.state.clusterer.feature_names
        ),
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
            code=(
                "ANOMALY_THRESHOLD_MET"
                if is_anomaly
                else "BELOW_ANOMALY_THRESHOLD"
            ),
            message=(
                "Anomaly score meets or exceeds the escalation threshold"
                if is_anomaly
                else "Anomaly score is below the escalation threshold"
            ),
        ),
        threshold=ThresholdMetadata(value=scorer.threshold),
    )

@app.post("/score/dbscan")
def score_dbscan(
    payload: DBSCANScoreRequest,
    request: Request,
):
    clusterer = request.app.state.clusterer

    transaction_types = {
        "CASH_IN",
        "CASH_OUT",
        "DEBIT",
        "PAYMENT",
        "TRANSFER",
    }

    features = {
        "amount": payload.amount,
        "velocity_10_steps": payload.velocity_10_steps,
        "amount_zscore_10_steps": payload.amount_zscore_10_steps,
        "destination_velocity_10_steps": payload.destination_velocity_10_steps,
        "destination_transaction_count": payload.destination_transaction_count,
    }

    for transaction_type in transaction_types:
        features[f"type_{transaction_type}"] = int(
            payload.type == transaction_type
        )

    feature_frame = pd.DataFrame(
        [features],
        columns=clusterer.feature_names,
    )

    cluster = int(
        clusterer.predict_clusters(feature_frame)[0]
    )
    pattern_result = PatternDetector.detect(
        features=feature_frame,
        metadata=None,
        cluster_labels=[cluster],
        amount_threshold=request.app.state.amount_threshold,
    )

    pattern = pattern_result.iloc[0]

    return {
        "cluster": cluster,
        "is_noise": cluster == -1,
        "patterns": pattern["patterns"].split(";") if pattern["patterns"] else [],
        "is_suspicious": bool(pattern["is_suspicious"]),
        "pattern_score": float(pattern["pattern_score"]),
        "detection_method": "DBSCAN_AND_PATTERN_DETECTOR",
        "model_version": request.app.state.pattern_model_version,
        "assignment_method": "nearest_core_point_approximation",
        "amount_threshold": request.app.state.amount_threshold,
    }

@app.post(
    "/anomalies",
    response_model=AnomalyResponse,
    status_code=status.HTTP_201_CREATED,
)
def save_anomaly(
    payload: AnomalyCreateRequest,
    db: Session = Depends(get_db),
) -> AnomalyResponse:

    repository = AnomalyRepository(db)

    try:
        result = repository.save_result(
            event_id=payload.event_id.strip(),
            anomaly_score=payload.anomaly_score,
            pattern_score=payload.pattern_score,
            is_anomaly=payload.is_anomaly,
            detection_method=payload.detection_method.strip(),
            pattern_codes=payload.pattern_codes,
            model_version=payload.model_version,
        )
        return result

    except IntegrityError:
        raise HTTPException(
            status_code=status.HTTP_404_NOT_FOUND,
            detail="Canonical transaction with the supplied event_id was not found",
        )

    except ValueError as error:
        raise HTTPException(
            status_code=status.HTTP_400_BAD_REQUEST,
            detail=str(error),
        )

    except SQLAlchemyError:
        raise HTTPException(
            status_code=status.HTTP_500_INTERNAL_SERVER_ERROR,
            detail="Failed to save anomaly result",
        )


@app.get(
    "/anomalies",
    response_model=list[AnomalyResponse],
)
def get_anomalies(
    limit: int = Query(default=100, ge=1, le=1000),
    db: Session = Depends(get_db),
) -> list[AnomalyResponse]:

    repository = AnomalyRepository(db)

    try:
        return repository.get_anomalies(limit=limit)

    except SQLAlchemyError:
        raise HTTPException(
            status_code=status.HTTP_500_INTERNAL_SERVER_ERROR,
            detail="Failed to retrieve anomaly results",
        )

@app.get(
    "/anomalies/recent",
    response_model=list[AnomalyResponse],
)
def get_recent_anomaly_results(
    limit: int = Query(default=100, ge=1, le=1000),
    db: Session = Depends(get_db),
) -> list[AnomalyResponse]:

    repository = AnomalyRepository(db)

    try:
        return repository.get_recent_results(limit=limit)

    except SQLAlchemyError:
        raise HTTPException(
            status_code=status.HTTP_500_INTERNAL_SERVER_ERROR,
            detail="Failed to retrieve recent anomaly results",
        )

@app.get(
    "/anomalies/{event_id}",
    response_model=list[AnomalyResponse],
)
def get_anomalies_by_event(
    event_id: str,
    db: Session = Depends(get_db),
) -> list[AnomalyResponse]:

    repository = AnomalyRepository(db)

    try:
        return repository.get_by_event_id(event_id)

    except SQLAlchemyError:
        raise HTTPException(
            status_code=status.HTTP_500_INTERNAL_SERVER_ERROR,
            detail="Failed to retrieve transaction anomaly history",
        )
