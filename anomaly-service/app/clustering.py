from __future__ import annotations

from pathlib import Path

import joblib
import numpy as np
import pandas as pd

from sklearn.cluster import DBSCAN
from sklearn.preprocessing import StandardScaler
from sklearn.neighbors import NearestNeighbors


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

        self.feature_names: list[str] | None = None
        self.is_fitted = False

    def _validate_features(
        self,
        features: pd.DataFrame,
    ) -> None:

        if not isinstance(features, pd.DataFrame):
            raise TypeError("Features must be a pandas DataFrame")

        if features.empty:
            raise ValueError("Feature data cannot be empty")

        if features.columns.duplicated().any():
            raise ValueError("Duplicate feature columns are not allowed")

        if features.isnull().any().any():
            raise ValueError("Features contain missing values")

        values = features.to_numpy(dtype=np.float64)

        if not np.isfinite(values).all():
            raise ValueError("Features contain invalid numeric values")

    def fit_predict(
        self,
        features: pd.DataFrame,
    ) -> np.ndarray:

        self._validate_features(features)

        self.feature_names = features.columns.tolist()

        values = features.to_numpy(dtype=np.float64)

        scaled_features = self.scaler.fit_transform(values)

        cluster_labels = self.model.fit_predict(
            scaled_features
        )

        self.is_fitted = True

        return cluster_labels

    def save(
        self,
        file_path: str | Path,
    ) -> Path:

        if not self.is_fitted:
            raise RuntimeError(
                "Cannot save DBSCAN model before fitting"
            )

        path = Path(file_path)
        path.parent.mkdir(parents=True, exist_ok=True)

        artifact = {
            "model": self.model,
            "scaler": self.scaler,
            "eps": self.eps,
            "min_samples": self.min_samples,
            "feature_names": self.feature_names,
            "model_type": "DBSCAN",
            "version": "1.0",
        }

        joblib.dump(artifact, path)

        return path

    @classmethod
    def load(
        cls,
        file_path: str | Path,
    ) -> "TransactionClusterer":

        path = Path(file_path)

        if not path.exists():
            raise FileNotFoundError(
                f"DBSCAN artifact not found: {path}"
            )

        artifact = joblib.load(path)

        required_keys = {
            "model",
            "scaler",
            "eps",
            "min_samples",
            "feature_names",
            "model_type",
        }

        if not required_keys.issubset(artifact):
            raise ValueError("Invalid DBSCAN artifact")

        if artifact["model_type"] != "DBSCAN":
            raise ValueError("Artifact is not a DBSCAN model")

        clusterer = cls(
            eps=artifact["eps"],
            min_samples=artifact["min_samples"],
        )

        clusterer.model = artifact["model"]
        clusterer.scaler = artifact["scaler"]
        clusterer.feature_names = artifact["feature_names"]
        clusterer.is_fitted = True

        return clusterer

    def transform(
        self,
        features: pd.DataFrame,
    ) -> np.ndarray:

        if not self.is_fitted:
            raise RuntimeError("DBSCAN model has not been fitted")

        self._validate_features(features)

        if features.columns.tolist() != self.feature_names:
            raise ValueError(
                "Feature columns do not match the fitted model"
            )

        return self.scaler.transform(
            features.to_numpy(dtype=np.float64)
        )

    def predict_clusters(
        self,
        features: pd.DataFrame,
    ) -> np.ndarray:

        if not self.is_fitted:
            raise RuntimeError("DBSCAN model has not been fitted")

        scaled_features = self.transform(features)

        core_samples = self.model.components_

        if len(core_samples) == 0:
            return np.full(len(features), -1, dtype=np.int32)

        nearest_neighbors = NearestNeighbors(
            n_neighbors=1,
            algorithm="auto",
        )

        nearest_neighbors.fit(core_samples)

        distances, indices = nearest_neighbors.kneighbors(
            scaled_features
        )

        core_labels = self.model.labels_[
            self.model.core_sample_indices_
        ]

        nearest_labels = core_labels[indices[:, 0]]

        predictions = np.where(
            distances[:, 0] <= self.eps,
            nearest_labels,
            -1,
        )

        return predictions.astype(np.int32)

    @staticmethod
    def summarize(
        cluster_labels: np.ndarray,
    ) -> dict:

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

        cluster_count = int(
            np.sum(unique_labels != -1)
        )

        return {
            "sample_size": int(len(labels)),
            "cluster_count": cluster_count,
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
            "cluster_sizes": cluster_sizes,
        }
