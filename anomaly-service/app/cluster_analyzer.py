from __future__ import annotations

import numpy as np
import pandas as pd


class ClusterAnalyzer:

    @staticmethod
    def analyze(
        features: pd.DataFrame,
        metadata: pd.DataFrame,
        cluster_labels: np.ndarray,
    ) -> pd.DataFrame:

        if len(features) != len(metadata):
            raise ValueError(
                "Features and metadata must have the same number of rows"
            )

        labels = np.asarray(cluster_labels)

        if len(labels) != len(features):
            raise ValueError(
                "Cluster labels must match the number of feature rows"
            )

        required_metadata = {"type", "isFraud"}
        missing = required_metadata - set(metadata.columns)

        if missing:
            raise ValueError(
                f"Missing metadata columns: {sorted(missing)}"
            )

        required_features = {
            "amount",
            "velocity_10_steps",
            "amount_zscore_10_steps",
            "destination_velocity_10_steps",
            "destination_transaction_count",
        }
        missing_features = required_features - set(features.columns)

        if missing_features:
            raise ValueError(
                f"Missing feature columns: {sorted(missing_features)}"
            )

        if not np.isfinite(
            features.to_numpy(dtype=np.float64)
        ).all():
            raise ValueError("Features contain invalid numeric values")

        analysis_data = features.reset_index(drop=True).copy()

        analysis_data["cluster"] = labels
        analysis_data["type"] = (
            metadata["type"].reset_index(drop=True).astype(str)
        )
        analysis_data["isFraud"] = (
            metadata["isFraud"].reset_index(drop=True)
        )

        results = []

        for cluster_id, group in analysis_data.groupby(
            "cluster",
            sort=True,
        ):

            transaction_count = len(group)
            fraud_count = int(group["isFraud"].sum())

            type_distribution = (
                group["type"]
                .value_counts()
                .to_dict()
            )

            results.append({
                "cluster": int(cluster_id),
                "is_noise": cluster_id == -1,
                "transaction_count": transaction_count,

                "average_amount": round(
                    float(group["amount"].mean()), 2
                ),
                "median_amount": round(
                    float(group["amount"].median()), 2
                ),

                "average_velocity": round(
                    float(group["velocity_10_steps"].mean()), 2
                ),
                "average_amount_zscore": round(
                    float(group["amount_zscore_10_steps"].mean()), 2
                ),

                "average_destination_velocity": round(
                    float(group["destination_velocity_10_steps"].mean()), 2
                ),
                "median_destination_velocity": round(
                    float(group["destination_velocity_10_steps"].median()), 2
                ),
                "average_destination_transaction_count": round(
                    float(group["destination_transaction_count"].mean()), 2
                ),
                "median_destination_transaction_count": round(
                    float(group["destination_transaction_count"].median()), 2
                ),

                "fraud_count": fraud_count,
                "fraud_rate": round(
                    fraud_count / transaction_count, 4
                ),
                "transaction_types": type_distribution,
            })

        return pd.DataFrame(results)
