from __future__ import annotations

from pathlib import Path
from typing import Iterator

import numpy as np
import pandas as pd


ROOT = Path(__file__).resolve().parents[2]

DEFAULT_DATA_PATH = (
    ROOT / "data" / "paysim" /
    "PS_20174392719_1491204439457_log.csv"
)

REQUIRED_COLUMNS = [
    "step",
    "type",
    "amount",
    "nameOrig",
    "oldbalanceOrg",
    "newbalanceOrig",
    "nameDest",
    "oldbalanceDest",
    "newbalanceDest",
    "isFraud",
    "isFlaggedFraud",
]

NUMERIC_COLUMNS = [
    "step",
    "amount",
    "oldbalanceOrg",
    "newbalanceOrig",
    "oldbalanceDest",
    "newbalanceDest",
    "isFraud",
    "isFlaggedFraud",
]

MODEL_EXCLUDED_COLUMNS = {
    "step",
    "nameOrig",
    "nameDest",
    "oldbalanceOrg",
    "newbalanceOrig",
    "oldbalanceDest",
    "newbalanceDest",
    "isFraud",
    "isFlaggedFraud",
}


class PaySimPreprocessor:

    def __init__(
        self,
        data_path: Path = DEFAULT_DATA_PATH,
        chunksize: int = 200_000,
    ):
        self.data_path = Path(data_path)
        self.chunksize = chunksize

        if self.chunksize < 1:
            raise ValueError("Chunk size must be greater than zero")

        if not self.data_path.exists():
            raise FileNotFoundError(
                f"PaySim dataset not found: {self.data_path}"
            )

    def validate_columns(self, df: pd.DataFrame) -> None:
        missing = set(REQUIRED_COLUMNS) - set(df.columns)

        if missing:
            raise ValueError(
                f"PaySim dataset is missing columns: {sorted(missing)}"
            )

    def clean_chunk(self, df: pd.DataFrame) -> pd.DataFrame:
        self.validate_columns(df)

        df = df.copy()

        for column in NUMERIC_COLUMNS:
            df[column] = pd.to_numeric(
                df[column],
                errors="coerce"
            )

        df = df.dropna(subset=REQUIRED_COLUMNS)

        df = df[
            np.isfinite(df[NUMERIC_COLUMNS]).all(axis=1)
        ]

        df = df[
            (df["step"] >= 0)
            & (df["amount"] >= 0)
            & (df["oldbalanceOrg"] >= 0)
            & (df["newbalanceOrig"] >= 0)
            & (df["oldbalanceDest"] >= 0)
            & (df["newbalanceDest"] >= 0)
            & (df["isFraud"].isin([0, 1]))
            & (df["isFlaggedFraud"].isin([0, 1]))
        ]

        df["step"] = df["step"].astype("int64")
        df["isFraud"] = df["isFraud"].astype("int8")
        df["isFlaggedFraud"] = df["isFlaggedFraud"].astype("int8")

        df["type"] = df["type"].astype("category")
        df["nameOrig"] = df["nameOrig"].astype("string")
        df["nameDest"] = df["nameDest"].astype("string")

        return df.reset_index(drop=True)

    def load_chunks(self) -> Iterator[pd.DataFrame]:
        for chunk in pd.read_csv(
            self.data_path,
            chunksize=self.chunksize,
        ):
            yield self.clean_chunk(chunk)

    def load_sample(
        self,
        sample_size: int = 100_000,
        random_state: int = 42,
    ) -> pd.DataFrame:

        if sample_size < 1:
            raise ValueError("Sample size must be greater than zero")

        sample_parts = []
        remaining = sample_size

        for chunk in self.load_chunks():
            if remaining <= 0:
                break

            if len(chunk) <= remaining:
                sample_parts.append(chunk)
                remaining -= len(chunk)
            else:
                sample_parts.append(
                    chunk.sample(
                        n=remaining,
                        random_state=random_state,
                    )
                )
                remaining = 0

        if not sample_parts:
            raise ValueError("No valid PaySim transactions found")

        return pd.concat(
            sample_parts,
            ignore_index=True,
        )

    @staticmethod
    def separate_features_and_labels(
        df: pd.DataFrame,
    ) -> tuple[pd.DataFrame, pd.Series]:

        labels = df["isFraud"].copy()

        features = df.drop(
            columns=list(MODEL_EXCLUDED_COLUMNS),
            errors="ignore",
        )

        return features, labels
