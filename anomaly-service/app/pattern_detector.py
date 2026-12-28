from __future__ import annotations

import numpy as np
import pandas as pd


class PatternDetector:

    DESTINATION_VELOCITY_THRESHOLD = 11
    DESTINATION_HISTORY_THRESHOLD = 35

    @staticmethod
    def detect(
        features: pd.DataFrame,
        metadata: pd.DataFrame | None,
        cluster_labels: np.ndarray,
        amount_threshold: float,
    ) -> pd.DataFrame:

        if (
            not np.isfinite(amount_threshold)
            or amount_threshold < 0
        ):
            raise ValueError(
                "amount_threshold must be a finite non-negative number"
            )

        if metadata is not None and len(features) != len(metadata):
            raise ValueError("Features and metadata row counts differ")

        labels = np.asarray(cluster_labels)

        if len(labels) != len(features):
            raise ValueError("Cluster labels row count differs")

        required = {
            "amount",
            "velocity_10_steps",
            "amount_zscore_10_steps",
            "destination_velocity_10_steps",
            "destination_transaction_count",
        }

        missing = required - set(features.columns)

        if missing:
            raise ValueError(f"Missing features: {sorted(missing)}")

        if not np.isfinite(
            features[list(required)].to_numpy(dtype=np.float64)
        ).all():
            raise ValueError("Features contain invalid numeric values")

        results = pd.DataFrame(index=features.index)

        results["cluster"] = labels
        results["amount"] = features["amount"]
        results["velocity_10_steps"] = features["velocity_10_steps"]
        results["amount_zscore_10_steps"] = (
            features["amount_zscore_10_steps"]
        )
        results["destination_velocity_10_steps"] = (
            features["destination_velocity_10_steps"]
        )
        results["destination_transaction_count"] = (
            features["destination_transaction_count"]
        )

        results["patterns"] = ""

        # DBSCAN noise indicator
        results.loc[
            results["cluster"] == -1,
            "patterns"
        ] += "DBSCAN_NOISE;"

        # Unusual transaction amount relative to origin history
        results.loc[
            results["amount_zscore_10_steps"].abs() >= 3,
            "patterns"
        ] += "UNUSUAL_AMOUNT;"

        # High origin transaction velocity
        results.loc[
            results["velocity_10_steps"] >= 5,
            "patterns"
        ] += "HIGH_TRANSACTION_VELOCITY;"

        results.loc[
            results["amount"] >= amount_threshold,
            "patterns"
        ] += "HIGH_TRANSACTION_AMOUNT;"

        # Destination indicators provide additional context.
        # They do not independently make a transaction suspicious.
        results.loc[
            results["destination_velocity_10_steps"]
            >= PatternDetector.DESTINATION_VELOCITY_THRESHOLD,
            "patterns"
        ] += "DESTINATION_HIGH_VELOCITY;"

        results.loc[
            results["destination_transaction_count"]
            >= PatternDetector.DESTINATION_HISTORY_THRESHOLD,
            "patterns"
        ] += "DESTINATION_HIGH_HISTORY;"

        results["patterns"] = results["patterns"].str.rstrip(";")

        # Only these patterns independently trigger suspicion.
        suspicious_patterns = (
            results["cluster"].eq(-1)
            | results["amount_zscore_10_steps"].abs().ge(3)
            | results["velocity_10_steps"].ge(5)
            | results["amount"].ge(amount_threshold)
        )

        results["is_suspicious"] = suspicious_patterns

        # Heuristic ranking score, not a calibrated fraud probability.
        results["pattern_score"] = (
            results["cluster"].eq(-1).astype(int)
            + results["amount_zscore_10_steps"].abs().ge(3).astype(int)
            + results["velocity_10_steps"].ge(5).astype(int)
            + results["amount"].ge(amount_threshold).astype(int)
        ).astype(float)

        return results.reset_index(drop=True)
