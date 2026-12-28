from __future__ import annotations

import argparse
import json
from pathlib import Path

import numpy as np
import pandas as pd

from app.preprocessing import PaySimPreprocessor
from app.feature_engineering import PaySimFeatureEngineer
from app.clustering import TransactionClusterer
from app.cluster_analyzer import ClusterAnalyzer
from app.pattern_detector import PatternDetector
from app.evaluation import ModelEvaluator
from app.experiment_tracker import ExperimentTracker


def parse_args():
    parser = argparse.ArgumentParser(
        description="Run ReconIQ PaySim anomaly analysis pipeline"
    )

    parser.add_argument(
        "--sample-size",
        type=int,
        default=10_000,
    )

    parser.add_argument(
        "--chunksize",
        type=int,
        default=200_000,
    )

    parser.add_argument(
        "--eps",
        type=float,
        default=1.5,
    )

    parser.add_argument(
        "--min-samples",
        type=int,
        default=10,
    )

    parser.add_argument(
        "--output",
        type=Path,
        default=Path("results"),
    )

    return parser.parse_args()



def load_engineered_sample(
    preprocessor: PaySimPreprocessor,
    sample_size: int,
    random_state: int = 42,
):
    engineer = PaySimFeatureEngineer()
    rng = np.random.default_rng(random_state)

    sampled_features = None
    sampled_metadata = None
    sampled_priorities = np.empty(0, dtype=np.float64)

    total_processed = 0

    for chunk in preprocessor.load_chunks():
        if chunk.empty:
            continue

        # Engineer every transaction in chronological order.
        features, metadata = engineer.transform_chunk(chunk)

        priorities = rng.random(len(features))

        if sampled_features is None:
            combined_features = features.reset_index(drop=True)
            combined_metadata = metadata.reset_index(drop=True)
            combined_priorities = priorities
        else:
            combined_features = pd.concat(
                [sampled_features, features.reset_index(drop=True)],
                ignore_index=True,
            )
            combined_metadata = pd.concat(
                [sampled_metadata, metadata.reset_index(drop=True)],
                ignore_index=True,
            )
            combined_priorities = np.concatenate(
                [sampled_priorities, priorities]
            )

        keep_count = min(sample_size, len(combined_priorities))

        # Retain the rows with the highest random priorities.
        selected_indices = np.argpartition(
            combined_priorities,
            -keep_count,
        )[-keep_count:]

        sampled_features = combined_features.iloc[
            selected_indices
        ].reset_index(drop=True)

        sampled_metadata = combined_metadata.iloc[
            selected_indices
        ].reset_index(drop=True)

        sampled_priorities = combined_priorities[selected_indices]

        total_processed += len(chunk)

    if sampled_features is None or sampled_features.empty:
        raise ValueError("No PaySim transactions were processed")

    print(f"Total transactions feature-engineered: {total_processed}")
    print(f"Transactions selected for analysis: {len(sampled_features)}")

    return sampled_features, sampled_metadata


def main():
    args = parse_args()

    if args.sample_size < 1:
        raise ValueError("Sample size must be greater than zero")

    args.output.mkdir(parents=True, exist_ok=True)

    print("\n[1/7] Loading and preprocessing PaySim data...")

    preprocessor = PaySimPreprocessor(
        chunksize=args.chunksize,
    )

    print("\n[2/7] Engineering transaction features...")

    features, metadata = load_engineered_sample(
        preprocessor,
        args.sample_size,
    )

    labels = metadata["isFraud"].to_numpy(dtype=np.int8)

    print(f"Transactions processed: {len(features)}")
    print(f"Features generated: {len(features.columns)}")
    print(f"Fraud transactions: {int(labels.sum())}")

    print("\n[3/7] Performing DBSCAN clustering...")

    clusterer = TransactionClusterer(
        eps=args.eps,
        min_samples=args.min_samples,
    )

    cluster_labels = clusterer.fit_predict(features)
    cluster_summary = clusterer.summarize(cluster_labels)

    model_path = Path("../models/dbscan_paysim_v1.joblib")

    amount_threshold = float(features["amount"].quantile(0.99))

    threshold_path = Path("../models/pattern_thresholds_v1.json")
    threshold_path.parent.mkdir(parents=True, exist_ok=True)

    with threshold_path.open("w", encoding="utf-8") as file:
        json.dump(
            {
                "amount_threshold": amount_threshold,
                "method": "training_sample_99th_percentile",
                "model_version": "1.0",
            },
            file,
            indent=4,
        )

    print(f"Pattern threshold saved: {threshold_path.resolve()}")
    print(f"Amount threshold: {amount_threshold}")

    saved_model = clusterer.save(model_path)

    print(f"DBSCAN model saved: {saved_model.resolve()}")

    print(json.dumps(cluster_summary, indent=4))

    print("\n[4/7] Analyzing transaction clusters...")

    cluster_analysis = ClusterAnalyzer.analyze(
        features,
        metadata,
        cluster_labels,
    )

    print(cluster_analysis.to_string(index=False))

    print("\n[5/7] Detecting suspicious transaction patterns...")

    amount_threshold = float(features["amount"].quantile(0.99))

    print(f"Amount threshold (99th percentile): {amount_threshold}")

    patterns = PatternDetector.detect(
        features,
        metadata,
        cluster_labels,
        amount_threshold=amount_threshold,
    )

    suspicious = patterns["is_suspicious"].to_numpy(dtype=np.int8)

    print("Pattern counts:")
    print(patterns["patterns"].value_counts().head(10))

    print(f"\nSuspicious transactions: {int(suspicious.sum())}")

    print("\n[6/7] Evaluating detection results...")

    pattern_scores = patterns["pattern_score"].to_numpy(dtype=np.float64)

    evaluation = ModelEvaluator.evaluate(
        actual_labels=labels,
        predicted_labels=suspicious,
        anomaly_scores=pattern_scores,
    )

    print(json.dumps(evaluation, indent=4))

    print("\n[7/7] Logging experiment to MLflow...")

    tracker = ExperimentTracker()

    run_id = tracker.log_experiment(
        run_name="PaySim-Person-B-Pattern-Analysis",
        parameters={
            "dataset": "PaySim",
            "sample_size": len(features),
            "clustering_algorithm": "DBSCAN",
            "eps": args.eps,
            "min_samples": args.min_samples,
            "feature_count": len(features.columns),
            "pattern_detection": "Rule-based",
            "scoring_method": "Heuristic pattern score (0-4)",
        },
        metrics={
            "accuracy": evaluation["accuracy"],
            "balanced_accuracy": evaluation["balanced_accuracy"],
            "precision": evaluation["precision"],
            "recall": evaluation["recall"],
            "specificity": evaluation["specificity"],
            "false_positive_rate": evaluation["false_positive_rate"],
            "f1_score": evaluation["f1_score"],
            "roc_auc": evaluation["roc_auc"],
            "pr_auc": evaluation["pr_auc"],
            "fraud_percentage": evaluation["class_distribution"]["fraud_percentage"],
            "cluster_count": cluster_summary["cluster_count"],
            "noise_points": cluster_summary["noise_points"],
            "suspicious_transactions": int(suspicious.sum()),
        },
        artifacts={
            "evaluation": evaluation,
            "cluster_summary": cluster_summary,
            "cluster_analysis": cluster_analysis.to_dict(
                orient="records"
            ),
            "pattern_counts": patterns["patterns"].value_counts().to_dict(),
        },
    )

    features_path = args.output / "engineered_features.csv"
    clusters_path = args.output / "cluster_analysis.csv"
    patterns_path = args.output / "pattern_results.csv"
    summary_path = args.output / "pipeline_summary.json"

    features.to_csv(features_path, index=False)
    cluster_analysis.to_csv(clusters_path, index=False)
    patterns.to_csv(patterns_path, index=False)

    summary = {
        "dataset": "PaySim",
        "processed_transactions": len(features),
        "feature_names": list(features.columns),
        "cluster_summary": cluster_summary,
        "evaluation": evaluation,
        "suspicious_transactions": int(suspicious.sum()),
        "mlflow_run_id": run_id,
        "database_storage": "disabled",
    }

    summary_path.write_text(
        json.dumps(summary, indent=4),
        encoding="utf-8",
    )

    print("\nPipeline completed successfully.")
    print(f"MLflow run ID: {run_id}")
    print(f"Results directory: {args.output.resolve()}")


if __name__ == "__main__":
    main()
