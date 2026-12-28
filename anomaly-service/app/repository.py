from __future__ import annotations

from datetime import datetime
from typing import Any

from sqlalchemy import (
    BigInteger,
    Boolean,
    DateTime,
    Float,
    Identity,
    Text,
    desc,
    func,
    select,
)
from sqlalchemy.dialects.postgresql import JSONB
from sqlalchemy.orm import Mapped, Session, mapped_column

from app.database import Base


class AnomalyResult(Base):
    __tablename__ = "anomaly_results"
    __table_args__ = {"schema": "anomaly_detection"}

    anomaly_id: Mapped[int] = mapped_column(
        BigInteger,
        Identity(),
        primary_key=True,
    )

    event_id: Mapped[str] = mapped_column(
        Text,
        nullable=False,
    )

    anomaly_score: Mapped[float | None] = mapped_column(Float, nullable=True)

    pattern_score: Mapped[float | None] = mapped_column(Float, nullable=True)

    is_anomaly: Mapped[bool] = mapped_column(
        Boolean,
        nullable=False,
    )

    detection_method: Mapped[str] = mapped_column(
        Text,
        nullable=False,
    )

    pattern_codes: Mapped[list[str]] = mapped_column(
        JSONB,
        nullable=False,
        default=list,
    )

    model_version: Mapped[str | None] = mapped_column(
        Text,
        nullable=True,
    )

    created_at: Mapped[datetime] = mapped_column(
        DateTime(timezone=True),
        nullable=False,
        server_default=func.now(),
    )


class AnomalyRepository:

    def __init__(self, db: Session):
        self.db = db

    
    def save_result(
        self,
        *,
        event_id: str,
        is_anomaly: bool,
        detection_method: str,
        anomaly_score: float | None = None,
        pattern_score: float | None = None,
        pattern_codes: list[str] | None = None,
        model_version: str | None = None,
    ) -> AnomalyResult:

        if not event_id.strip():
            raise ValueError("Event ID cannot be empty")

        if not detection_method.strip():
            raise ValueError("Detection method cannot be empty")

        if anomaly_score is None and pattern_score is None:
            raise ValueError(
                "At least one of anomaly_score or pattern_score must be provided"
            )

        if anomaly_score is not None:
            if not 0.0 <= anomaly_score <= 1.0:
                raise ValueError(
                    "Anomaly score must be between 0 and 1"
                )

        if pattern_score is not None:
            if not 0.0 <= pattern_score <= 4.0:
                raise ValueError(
                    "Pattern score must be between 0 and 4"
                )

        result = AnomalyResult(
            event_id=event_id,
            anomaly_score=anomaly_score,
            pattern_score=pattern_score,
            is_anomaly=is_anomaly,
            detection_method=detection_method,
            pattern_codes=pattern_codes or [],
            model_version=model_version,
        )

        try:
            self.db.add(result)
            self.db.commit()
            self.db.refresh(result)
            return result
        except Exception:
            self.db.rollback()
            raise


    def get_by_event_id(
        self,
        event_id: str,
    ) -> list[AnomalyResult]:

        statement = (
            select(AnomalyResult)
            .where(AnomalyResult.event_id == event_id)
            .order_by(desc(AnomalyResult.created_at))
        )

        return list(self.db.scalars(statement).all())

    def get_anomalies(
        self,
        *,
        limit: int = 100,
    ) -> list[AnomalyResult]:

        if limit < 1:
            raise ValueError("Limit must be greater than zero")

        statement = (
            select(AnomalyResult)
            .where(AnomalyResult.is_anomaly.is_(True))
            .order_by(desc(AnomalyResult.created_at))
            .limit(limit)
        )

        return list(self.db.scalars(statement).all())

    def get_recent_results(
        self,
        *,
        limit: int = 100,
    ) -> list[AnomalyResult]:

        if limit < 1:
            raise ValueError("Limit must be greater than zero")

        statement = (
            select(AnomalyResult)
            .order_by(desc(AnomalyResult.created_at))
            .limit(limit)
        )

        return list(self.db.scalars(statement).all())