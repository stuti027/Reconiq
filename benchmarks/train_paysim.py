#!/usr/bin/env python3
"""Train and evaluate an unsupervised PaySim anomaly model."""

from __future__ import annotations

import argparse
import json
import tempfile
from collections import deque
from pathlib import Path
from typing import Any

import joblib
import numpy as np
import pandas as pd
from sklearn.cluster import DBSCAN
from sklearn.ensemble import IsolationForest
from sklearn.metrics import average_precision_score, roc_auc_score
from sklearn.model_selection import train_test_split
from sklearn.pipeline import Pipeline
from sklearn.preprocessing import StandardScaler


ROOT = Path(__file__).resolve().parents[1]
DEFAULT_DATA_DIR = ROOT / "data" / "paysim"
TYPE_CATEGORIES = ("CASH_IN", "CASH_OUT", "DEBIT", "PAYMENT", "TRANSFER")
WINDOW_STEPS = 10
FRAUD_LABEL = "isFraud"
FORBIDDEN_FEATURES = {
    "oldbalanceOrg",
    "newbalanceOrig",
    "oldbalanceDest",
    "newbalanceDest",
    "isFraud",
    "isFlaggedFraud",
}
BASE_FEATURE_NAMES = (
    "amount",
    "velocity_10_steps",
    "amount_zscore_10_steps",
)
FEATURE_NAMES = (
    *BASE_FEATURE_NAMES,
    *(f"type_{category}" for category in TYPE_CATEGORIES),
)


def parse_args() -> argparse.Namespace:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--data-dir", type=Path, default=DEFAULT_DATA_DIR)
    parser.add_argument("--chunksize", type=int, default=200_000)
    parser.add_argument("--train-sample-size", type=int, default=500_000)
    parser.add_argument("--dbscan-sample-size", type=int, default=5_000)
    args = parser.parse_args()
    if args.chunksize < 1 or args.train_sample_size < 1 or args.dbscan_sample_size < 1:
        parser.error("chunk and sample sizes must be greater than zero")
    return args


def csv_paths(data_dir: Path) -> list[Path]:
    paths = sorted(data_dir.glob("*.csv"))
    if not paths:
        raise FileNotFoundError(f"No PaySim CSV files found in {data_dir}")
    return paths


def count_rows(paths: list[Path]) -> int:
    total = 0
    for path in paths:
        with path.open("r", encoding="utf-8-sig", newline="") as stream:
            row_count = sum(1 for _ in stream) - 1
        if row_count < 0:
            raise ValueError(f"CSV has no header: {path}")
        total += row_count
    if total == 0:
        raise ValueError("PaySim CSV files contain no transaction rows")
    return total


def feature_row(
    amount: float,
    transaction_type: str,
    account: str,
    step: int,
    histories: dict[str, deque[tuple[int, float]]],
) -> tuple[np.ndarray, int]:
    history = histories.setdefault(account, deque())
    cutoff = step - WINDOW_STEPS + 1
    while history and history[0][0] < cutoff:
        history.popleft()

    prior_amounts = [value for _, value in history]
    velocity = len(prior_amounts) + 1
    if len(prior_amounts) > 1:
        mean = float(np.mean(prior_amounts))
        standard_deviation = float(np.std(prior_amounts))
        zscore = (amount - mean) / standard_deviation if standard_deviation > 0 else 0.0
    else:
        zscore = 0.0
    zscore = float(np.clip(zscore, -20.0, 20.0))
    history.append((step, amount))

    try:
        category_index = TYPE_CATEGORIES.index(transaction_type)
    except ValueError as error:
        raise ValueError(f"Unexpected PaySim transaction type: {transaction_type}") from error

    row = np.zeros(len(FEATURE_NAMES), dtype=np.float32)
    row[0] = amount
    row[1] = velocity
    row[2] = zscore
    row[len(BASE_FEATURE_NAMES) + category_index] = 1.0
    return row, category_index


def feature_memmap(
    paths: list[Path],
    row_count: int,
    chunksize: int,
    temporary_directory: str,
) -> tuple[np.memmap, np.memmap, np.memmap]:
    features = np.memmap(
        Path(temporary_directory) / "features.dat",
        dtype=np.float32,
        mode="w+",
        shape=(row_count, len(FEATURE_NAMES)),
    )
    labels = np.memmap(
        Path(temporary_directory) / "labels.dat",
        dtype=np.uint8,
        mode="w+",
        shape=(row_count,),
    )
    type_codes = np.memmap(
        Path(temporary_directory) / "types.dat",
        dtype=np.uint8,
        mode="w+",
        shape=(row_count,),
    )
    histories: dict[str, deque[tuple[int, float]]] = {}
    step_buckets: deque[tuple[int, set[str]]] = deque()
    current_step: int | None = None
    current_accounts: set[str] = set()
    rows_written = 0
    previous_step: int | None = None

    usecols = ["step", "type", "amount", "nameOrig", FRAUD_LABEL]
    dtypes = {
        "step": "uint16",
        "type": "category",
        "amount": "float32",
        "nameOrig": "string",
        FRAUD_LABEL: "uint8",
    }
    for path in paths:
        for chunk in pd.read_csv(
            path,
            usecols=usecols,
            dtype=dtypes,
            chunksize=chunksize,
        ):
            required = [*usecols]
            if chunk[required].isna().any().any():
                raise ValueError(f"Missing values in feature or label columns in {path}")
            steps = chunk["step"].to_numpy(dtype=np.int64, copy=False)
            amounts = chunk["amount"].to_numpy(dtype=np.float32, copy=False)
            accounts = chunk["nameOrig"].astype(str).to_numpy()
            transaction_types = chunk["type"].astype(str).to_numpy()
            fraud_labels = chunk[FRAUD_LABEL].to_numpy(dtype=np.uint8, copy=False)

            if np.any(steps[1:] < steps[:-1]):
                raise ValueError(
                    f"{path.name} is not ordered by ascending step; rolling features "
                    "require chronological input"
                )

            for step_value, amount_value, account, transaction_type, label in zip(
                steps, amounts, accounts, transaction_types, fraud_labels
            ):
                step = int(step_value)
                if previous_step is not None and step < previous_step:
                    raise ValueError(
                        f"PaySim files are not chronologically ordered at step {step}"
                    )

                if step != current_step:
                    current_step = step
                    current_accounts = set()
                    step_buckets.append((step, current_accounts))
                    earliest_active_step = step - WINDOW_STEPS + 1
                    while step_buckets and step_buckets[0][0] < earliest_active_step:
                        expired_step, expired_accounts = step_buckets.popleft()
                        for expired_account in expired_accounts:
                            history = histories.get(expired_account)
                            if history and history[-1][0] <= expired_step:
                                del histories[expired_account]

                current_accounts.add(account)
                row, category_index = feature_row(
                    float(amount_value),
                    transaction_type,
                    account,
                    step,
                    histories,
                )
                features[rows_written] = row
                labels[rows_written] = label
                type_codes[rows_written] = category_index
                rows_written += 1
                previous_step = step

    if rows_written != row_count:
        raise ValueError(
            f"CSV row count changed while reading: counted {row_count}, loaded {rows_written}"
        )
    features.flush()
    labels.flush()
    type_codes.flush()
    return features, labels, type_codes


def score_in_chunks(
    pipeline: Pipeline,
    features: np.memmap,
    chunk_size: int,
    score_lower: float,
    score_upper: float,
) -> np.ndarray:
    raw_scores = np.empty(features.shape[0], dtype=np.float32)
    for start in range(0, features.shape[0], chunk_size):
        end = min(start + chunk_size, features.shape[0])
        raw_scores[start:end] = -pipeline.decision_function(features[start:end])
    return np.clip(
        (raw_scores - score_lower) / (score_upper - score_lower),
        0.0,
        1.0,
    )


def stratified_indices(
    type_codes: np.memmap, sample_size: int, random_state: int
) -> np.ndarray:
    count = len(type_codes)
    selected_count = min(sample_size, count)
    if selected_count == count:
        return np.arange(count)
    indices, _ = train_test_split(
        np.arange(count),
        train_size=selected_count,
        stratify=np.asarray(type_codes),
        random_state=random_state,
    )
    return np.sort(indices)


def precision_at_k(labels: np.ndarray, scores: np.ndarray) -> tuple[float, int]:
    k = max(1, int(np.count_nonzero(labels)))
    highest = np.argpartition(scores, -k)[-k:]
    return float(np.mean(labels[highest])), k


def main() -> int:
    args = parse_args()
    paths = csv_paths(args.data_dir)
    row_count = count_rows(paths)
    forbidden = FORBIDDEN_FEATURES.intersection(FEATURE_NAMES)
    if forbidden:
        raise AssertionError(
            f"Leakage guard failed; forbidden training features: {sorted(forbidden)}"
        )

    with tempfile.TemporaryDirectory(prefix="reconiq-paysim-") as temp_dir:
        features, labels, type_codes = feature_memmap(
            paths,
            row_count,
            args.chunksize,
            temp_dir,
        )
        rng = np.random.default_rng(42)
        training_count = min(args.train_sample_size, row_count)
        train_indices = (
            np.arange(row_count)
            if training_count == row_count
            else np.sort(rng.choice(row_count, size=training_count, replace=False))
        )

        pipeline = Pipeline(
            [
                ("scaler", StandardScaler()),
                (
                    "isolation_forest",
                    IsolationForest(
                        contamination=0.0013,
                        random_state=42,
                        n_jobs=-1,
                    ),
                ),
            ]
        )
        pipeline.fit(features[train_indices])

        training_raw_scores = -pipeline.decision_function(features[train_indices])
        score_lower, score_upper = np.quantile(
            training_raw_scores,
            [0.95, 1.0 - 0.0013],
        )
        print("Training raw score quantiles:")
        for q in [0, 0.5, 0.90, 0.95, 0.99, 0.9987, 1.0]:
            print(f"{q:.4f}: {np.quantile(training_raw_scores, q):.8f}")

        print("Scores above zero:", np.count_nonzero(training_raw_scores > 0))
        print("Scores below zero:", np.count_nonzero(training_raw_scores < 0))
        if (
            not np.isfinite(score_lower)
            or not np.isfinite(score_upper)
            or score_upper <= score_lower
        ):
            raise ValueError("Unable to calibrate anomaly scores from training rows")
        pipeline.anomaly_score_calibration_ = {
            "lower": float(score_lower),
            "upper": float(score_upper),
            "transform": "clip((-decision_function - lower) / (upper - lower), 0, 1)",
        }

        scores = score_in_chunks(
            pipeline,
            features,
            args.chunksize,
            float(score_lower),
            float(score_upper),
        )
        y = np.asarray(labels, dtype=np.uint8)
        if np.unique(y).size != 2:
            raise ValueError("PaySim evaluation requires both isFraud classes")
        roc_auc = float(roc_auc_score(y, scores))
        pr_auc = float(average_precision_score(y, scores))
        precision_k, k = precision_at_k(y, scores)
        threshold = 0.7
        threshold_predictions = scores >= threshold
        fraud_count = int(np.count_nonzero(y))
        recall_threshold = (
            float(np.count_nonzero(threshold_predictions & (y == 1)) / fraud_count)
            if fraud_count
            else 0.0
        )
        precision_threshold = (
            float(np.count_nonzero(threshold_predictions & (y == 1))
                  / np.count_nonzero(threshold_predictions))
            if np.any(threshold_predictions)
            else 0.0
        )

        dbscan_indices = stratified_indices(
            type_codes,
            args.dbscan_sample_size,
            random_state=42,
        )
        scaled_dbscan_features = pipeline.named_steps["scaler"].transform(
            features[dbscan_indices]
        )
        cluster_labels = DBSCAN(
            eps=1.5,
            min_samples=10,
            n_jobs=-1,
        ).fit_predict(scaled_dbscan_features)
        unique_clusters, cluster_sizes = np.unique(
            cluster_labels[cluster_labels >= 0],
            return_counts=True,
        )
        dbscan_result = {
            "sample_size": int(len(dbscan_indices)),
            "eps": 1.5,
            "min_samples": 10,
            "cluster_count": int(len(unique_clusters)),
            "noise_points": int(np.count_nonzero(cluster_labels == -1)),
            "largest_cluster_size": int(cluster_sizes.max()) if len(cluster_sizes) else 0,
        }

        models_dir = ROOT / "models"
        results_dir = ROOT / "benchmarks" / "results"
        models_dir.mkdir(parents=True, exist_ok=True)
        results_dir.mkdir(parents=True, exist_ok=True)
        model_path = models_dir / "iforest_paysim_v1.joblib"
        joblib.dump(pipeline, model_path)

        summary: dict[str, Any] = {
            "dataset": [path.name for path in paths],
            "rows": row_count,
            "training_rows": int(len(train_indices)),
            "features": list(FEATURE_NAMES),
            "leakage_guard": {
                "forbidden_columns_excluded": sorted(FORBIDDEN_FEATURES),
                "included_for_training": sorted(forbidden),
            },
            "rolling_window_steps": WINDOW_STEPS,
            "model": {
                "pipeline": ["StandardScaler", "IsolationForest"],
                "contamination": 0.0013,
                "random_state": 42,
                "n_jobs": -1,
                "anomaly_score_calibration": pipeline.anomaly_score_calibration_,
            },
            "metrics": {
                "roc_auc": roc_auc,
                "pr_auc": pr_auc,
                "precision_at_k": precision_k,
                "precision_at_k_k": k,
                "recall_at_anomaly_score_gte_0_7": recall_threshold,
                "precision_at_anomaly_score_gte_0_7": precision_threshold,
                "anomaly_score_threshold": threshold,
                "fraud_count": fraud_count,
            },
            "dbscan": dbscan_result,
            "model_artifact": str(model_path.relative_to(ROOT)),
        }
        results_path = results_dir / "paysim_eval.json"
        results_path.write_text(json.dumps(summary, indent=2) + "\n", encoding="utf-8")
        del features, labels, type_codes, y, scores

    print(json.dumps(summary, indent=2))
    print(f"Saved model to {model_path}")
    print(f"Saved metrics to {results_path}")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
