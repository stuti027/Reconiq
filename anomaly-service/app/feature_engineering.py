from __future__ import annotations

from collections import deque

import numpy as np
import pandas as pd


TYPE_CATEGORIES = (
    "CASH_IN",
    "CASH_OUT",
    "DEBIT",
    "PAYMENT",
    "TRANSFER",
)

WINDOW_STEPS = 10

BASE_FEATURE_NAMES = (
    "amount",
    "velocity_10_steps",
    "amount_zscore_10_steps",
    "destination_velocity_10_steps",
    "destination_transaction_count",
)

FEATURE_NAMES = (
    *BASE_FEATURE_NAMES,
    *(f"type_{category}" for category in TYPE_CATEGORIES),
)


class PaySimFeatureEngineer:

    def __init__(self):
        # Originating account -> previous (step, amount) transactions
        self.histories: dict[str, deque[tuple[int, float]]] = {}

        # Destination account -> previous transaction steps
        self.destination_histories: dict[
            str, deque[int]
        ] = {}

        # Destination account -> total previous transaction count
        self.destination_counts: dict[str, int] = {}

        # Tracks accounts whose recent history can be removed
        self.step_buckets: deque[
            tuple[int, set[str]]
        ] = deque()

        self.current_step: int | None = None
        self.current_accounts: set[str] = set()
        self.previous_step: int | None = None

    def transform_chunk(
        self,
        df: pd.DataFrame,
    ) -> tuple[pd.DataFrame, pd.DataFrame]:

        required = {
            "step",
            "type",
            "amount",
            "nameOrig",
            "nameDest",
            "isFraud",
        }

        missing = required - set(df.columns)

        if missing:
            raise ValueError(
                f"Missing required columns: {sorted(missing)}"
            )

        if df.empty:
            raise ValueError("Input chunk is empty")

        steps = df["step"].to_numpy(dtype=np.int64)
        amounts = df["amount"].to_numpy(dtype=np.float64)
        accounts = df["nameOrig"].astype(str).to_numpy()
        destinations = df["nameDest"].astype(str).to_numpy()
        transaction_types = df["type"].astype(str).to_numpy()

        if np.any(steps[1:] < steps[:-1]):
            raise ValueError(
                "Transactions must be ordered by ascending step"
            )

        if (
            self.previous_step is not None
            and steps[0] < self.previous_step
        ):
            raise ValueError(
                "Input chunks are not chronologically ordered"
            )

        feature_matrix = np.zeros(
            (len(df), len(FEATURE_NAMES)),
            dtype=np.float32,
        )

        for index, (
            step_value,
            amount_value,
            account,
            destination,
            transaction_type,
        ) in enumerate(
            zip(
                steps,
                amounts,
                accounts,
                destinations,
                transaction_types,
            )
        ):

            step = int(step_value)
            amount = float(amount_value)

            if not np.isfinite(amount) or amount < 0:
                raise ValueError("Invalid transaction amount")

            if transaction_type not in TYPE_CATEGORIES:
                raise ValueError(
                    f"Unexpected transaction type: {transaction_type}"
                )

            # Start tracking a new transaction step.
            if step != self.current_step:

                self.current_step = step
                self.current_accounts = set()

                self.step_buckets.append(
                    (step, self.current_accounts)
                )

                earliest_active_step = (
                    step - WINDOW_STEPS + 1
                )

                # Remove expired rolling histories.
                while (
                    self.step_buckets
                    and self.step_buckets[0][0]
                    < earliest_active_step
                ):
                    expired_step, expired_accounts = (
                        self.step_buckets.popleft()
                    )

                    for expired_account in expired_accounts:

                        origin_history = self.histories.get(
                            expired_account
                        )

                        if (
                            origin_history
                            and origin_history[-1][0] <= expired_step
                        ):
                            del self.histories[expired_account]

                        destination_history = (
                            self.destination_histories.get(
                                expired_account
                            )
                        )

                        if (
                            destination_history
                            and destination_history[-1]
                            <= expired_step
                        ):
                            del self.destination_histories[
                                expired_account
                            ]

            # Track both originating and destination accounts
            # for rolling-history cleanup.
            self.current_accounts.add(account)
            self.current_accounts.add(destination)

            # -------------------------------
            # Originating account features
            # -------------------------------

            history = self.histories.setdefault(
                account,
                deque(),
            )

            cutoff = step - WINDOW_STEPS + 1

            while history and history[0][0] < cutoff:
                history.popleft()

            previous_amounts = [
                value for _, value in history
            ]

            velocity = len(previous_amounts) + 1

            if len(previous_amounts) > 1:
                mean = float(np.mean(previous_amounts))
                std = float(np.std(previous_amounts))

                zscore = (
                    (amount - mean) / std
                    if std > 0
                    else 0.0
                )
            else:
                zscore = 0.0

            zscore = float(
                np.clip(zscore, -20.0, 20.0)
            )

            # -------------------------------
            # Destination account features
            # -------------------------------

            destination_history = (
                self.destination_histories.setdefault(
                    destination,
                    deque(),
                )
            )

            while (
                destination_history
                and destination_history[0] < cutoff
            ):
                destination_history.popleft()

            # Count previous destination transactions only.
            destination_velocity = len(
                destination_history
            )

            destination_count = self.destination_counts.get(
                destination,
                0,
            )

            # -------------------------------
            # Update histories after features
            # -------------------------------

            history.append((step, amount))

            destination_history.append(step)

            self.destination_counts[destination] = (
                destination_count + 1
            )

            category_index = TYPE_CATEGORIES.index(
                transaction_type
            )

            feature_matrix[index, 0] = amount
            feature_matrix[index, 1] = velocity
            feature_matrix[index, 2] = zscore
            feature_matrix[index, 3] = destination_velocity
            feature_matrix[index, 4] = destination_count

            feature_matrix[
                index,
                len(BASE_FEATURE_NAMES) + category_index,
            ] = 1.0

            self.previous_step = step

        features = pd.DataFrame(
            feature_matrix,
            columns=FEATURE_NAMES,
            index=df.index,
        )

        metadata = df[
            [
                "step",
                "nameOrig",
                "nameDest",
                "type",
                "isFraud",
            ]
        ].copy()

        return features, metadata
