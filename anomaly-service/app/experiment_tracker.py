from __future__ import annotations

import json
import tempfile
from pathlib import Path
from typing import Any

import mlflow


class ExperimentTracker:

    def __init__(
        self,
        experiment_name: str = "ReconIQ-PaySim-Anomaly-Detection",
        tracking_uri: str = "sqlite:///mlflow.db",
    ):
        mlflow.set_tracking_uri(tracking_uri)
        mlflow.set_experiment(experiment_name)

    def log_experiment(
        self,
        run_name: str,
        parameters: dict[str, Any],
        metrics: dict[str, float | int],
        artifacts: dict[str, Any] | None = None,
    ) -> str:

        with mlflow.start_run(run_name=run_name) as run:

            mlflow.log_params(parameters)

            numeric_metrics = {
                key: float(value)
                for key, value in metrics.items()
                if isinstance(value, (int, float))
                and not isinstance(value, bool)
            }

            mlflow.log_metrics(numeric_metrics)

            if artifacts is not None:
                with tempfile.TemporaryDirectory() as temp_dir:
                    artifact_file = Path(temp_dir) / "experiment_results.json"

                    artifact_file.write_text(
                        json.dumps(artifacts, indent=4, default=str),
                        encoding="utf-8",
                    )

                    mlflow.log_artifact(str(artifact_file))

            return run.info.run_id
