from __future__ import annotations

import json
import math
from pathlib import Path
from typing import Literal

import joblib
import numpy as np


TYPE_CATEGORIES = ("CASH_IN", "CASH_OUT", "DEBIT", "PAYMENT", "TRANSFER")
FEATURE_NAMES = (
    "amount",
    "velocity_10_steps",
    "amount_zscore_10_steps",
    *(f"type_{category}" for category in TYPE_CATEGORIES),
)
THRESHOLD = 0.7
TransactionType = Literal["CASH_IN", "CASH_OUT", "DEBIT", "PAYMENT", "TRANSFER"]


class AnomalyScorer:
    def __init__(self, model_path: Path, evaluation_path: Path) -> None:
        self.pipeline = joblib.load(model_path)
        evaluation = json.loads(evaluation_path.read_text(encoding="utf-8"))
        calibration = evaluation["model"]["anomaly_score_calibration"]
        self.lower = float(calibration["lower"])
        self.upper = float(calibration["upper"])
        self.threshold = float(evaluation["metrics"]["anomaly_score_threshold"])

        model_calibration = getattr(self.pipeline, "anomaly_score_calibration_", None)
        if model_calibration is None:
            raise ValueError("Model artifact is missing anomaly score calibration")
        if not math.isclose(model_calibration["lower"], self.lower, rel_tol=0.0, abs_tol=1e-12):
            raise ValueError("Model and evaluation calibration lower bounds differ")
        if not math.isclose(model_calibration["upper"], self.upper, rel_tol=0.0, abs_tol=1e-12):
            raise ValueError("Model and evaluation calibration upper bounds differ")
        if self.upper <= self.lower:
            raise ValueError("Anomaly score calibration bounds are invalid")
        if self.threshold != THRESHOLD:
            raise ValueError(f"Expected anomaly threshold {THRESHOLD}, got {self.threshold}")
        if evaluation["features"] != list(FEATURE_NAMES):
            raise ValueError("Evaluation feature order does not match the canonical feature order")
        if getattr(self.pipeline, "n_features_in_", None) != len(FEATURE_NAMES):
            raise ValueError("Model feature count does not match the canonical feature count")

    def score(
        self,
        *,
        amount: float,
        velocity_10_steps: int,
        amount_zscore_10_steps: float,
        transaction_type: TransactionType,
    ) -> float:
        features = np.zeros(len(FEATURE_NAMES), dtype=np.float32)
        features[0] = amount
        features[1] = velocity_10_steps
        features[2] = amount_zscore_10_steps
        features[3 + TYPE_CATEGORIES.index(transaction_type)] = 1.0

        raw_score = -float(self.pipeline.decision_function(features.reshape(1, -1))[0])
        return float(np.clip((raw_score - self.lower) / (self.upper - self.lower), 0.0, 1.0))
