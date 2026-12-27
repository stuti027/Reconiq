from __future__ import annotations

import numpy as np
import pandas as pd

from sklearn.cluster import DBSCAN
from sklearn.preprocessing import StandardScaler


class TransactionClusterer:

    def __init__(
        self,
        eps: float = 1.5,
        min_samples: int = 10,
    ):
        if eps <= 0:
            raise ValueError("eps must be greater than zero")

        if min_samples < 2:
            raise ValueError("min_samples must be at least 2")

        self.eps = eps
        self.min_samples = min_samples

        self.scaler = StandardScaler()
        self.model = DBSCAN(
            eps=self.eps,
            min_samples=self.min_samples,
            n_jobs=-1,
        )

    def fit_predict(
        self,
        features: pd.DataFrame,
    ) -> np.ndarray:

        if features.empty:
            raise ValueError("Feature data cannot be empty")

        if features.isnull().any().any():
            raise ValueError("Features contain missing values")

        values = features.to_numpy(dtype=np.float64)

        if not np.isfinite(values).all():
            raise ValueError("Features contain invalid numeric values")

        scaled_features = self.scaler.fit_transform(values)

        cluster_labels = self.model.fit_predict(
            scaled_features
        )

        return cluster_labels

    @staticmethod
    def summarize(
        cluster_labels: np.ndarray,
    ) -> dict[str, int | float]:

        labels = np.asarray(cluster_labels)

        if labels.size == 0:
            raise ValueError("Cluster labels cannot be empty")

        unique_labels, counts = np.unique(
            labels,
            return_counts=True,
        )

        cluster_sizes = {
            int(label): int(count)
            for label, count in zip(unique_labels, counts)
        }

        noise_points = int(np.sum(labels == -1))

        cluster_count = len(
            unique_labels[unique_labels != -1]
        )

        return {
            "sample_size": int(len(labels)),
            "cluster_count": int(cluster_count),
            "noise_points": noise_points,
            "noise_percentage": round(
                noise_points / len(labels) * 100,
                2,
            ),
            "largest_cluster_size": max(
                [
                    count
                    for label, count in cluster_sizes.items()
                    if label != -1
                ],
                default=0,
            ),
        }
