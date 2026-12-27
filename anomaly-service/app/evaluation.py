from __future__ import annotations

import numpy as np
from sklearn.metrics import (
    accuracy_score,
    confusion_matrix,
    f1_score,
    precision_score,
    recall_score,
    roc_auc_score,
)


class ModelEvaluator:

    @staticmethod
    def evaluate(
        actual_labels: np.ndarray,
        predicted_labels: np.ndarray,
        anomaly_scores: np.ndarray | None = None,
    ) -> dict:

        actual = np.asarray(actual_labels, dtype=np.int8)
        predicted = np.asarray(predicted_labels, dtype=np.int8)

        if actual.ndim != 1 or predicted.ndim != 1:
            raise ValueError("Labels must be one-dimensional")

        if len(actual) == 0 or len(actual) != len(predicted):
            raise ValueError("Label arrays must have equal non-zero lengths")

        if not np.isin(actual, [0, 1]).all():
            raise ValueError("Actual labels must contain only 0 and 1")

        if not np.isin(predicted, [0, 1]).all():
            raise ValueError("Predicted labels must contain only 0 and 1")

        if len(np.unique(actual)) < 2:
            raise ValueError(
                "ROC-AUC requires both classes in actual labels"
            )

        tn, fp, fn, tp = confusion_matrix(
            actual,
            predicted,
            labels=[0, 1],
        ).ravel()

        results = {
            "sample_size": int(len(actual)),
            "accuracy": float(accuracy_score(actual, predicted)),
            "precision": float(
                precision_score(actual, predicted, zero_division=0)
            ),
            "recall": float(
                recall_score(actual, predicted, zero_division=0)
            ),
            "f1_score": float(
                f1_score(actual, predicted, zero_division=0)
            ),
            "confusion_matrix": {
                "true_negative": int(tn),
                "false_positive": int(fp),
                "false_negative": int(fn),
                "true_positive": int(tp),
            },
        }

        if anomaly_scores is not None:
            scores = np.asarray(anomaly_scores, dtype=np.float64)

            if scores.ndim != 1 or len(scores) != len(actual):
                raise ValueError(
                    "Anomaly scores must match the label array"
                )

            if not np.isfinite(scores).all():
                raise ValueError("Anomaly scores contain invalid values")

            results["roc_auc"] = float(
                roc_auc_score(actual, scores)
            )

        return results
