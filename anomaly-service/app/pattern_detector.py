from __future__ import annotations

import numpy as np
import pandas as pd


class PatternDetector:

    @staticmethod
    def detect(
        features: pd.DataFrame,
        metadata: pd.DataFrame,
        cluster_labels: np.ndarray,
    ) -> pd.DataFrame:

        if len(features) != len(metadata):
            raise ValueError("Features and metadata row counts differ")

        labels = np.asarray(cluster_labels)

        if len(labels) != len(features):
            raise ValueError("Cluster labels row count differs")

        required = {
            "amount",
            "velocity_10_steps",
            "amount_zscore_10_steps",
        }

        missing = required - set(features.columns)

        if missing:
            raise ValueError(f"Missing features: {sorted(missing)}")

        results = pd.DataFrame(index=features.index)

        results["cluster"] = labels
        results["amount"] = features["amount"]
        results["velocity_10_steps"] = features["velocity_10_steps"]
        results["amount_zscore_10_steps"] = (
            features["amount_zscore_10_steps"]
        )

        results["patterns"] = ""

        results.loc[
            results["cluster"] == -1,
            "patterns"
        ] += "DBSCAN_NOISE;"

        results.loc[
            results["amount_zscore_10_steps"].abs() >= 3,
            "patterns"
        ] += "UNUSUAL_AMOUNT;"

        results.loc[
            results["velocity_10_steps"] >= 5,
            "patterns"
        ] += "HIGH_TRANSACTION_VELOCITY;"

        results.loc[
            results["amount"] >= features["amount"].quantile(0.99),
            "patterns"
        ] += "HIGH_TRANSACTION_AMOUNT;"

        results["is_suspicious"] = (
            results["patterns"] != ""
        )

        results["patterns"] = (
            results["patterns"]
            .str.rstrip(";")
        )

        return results.reset_index(drop=True)
