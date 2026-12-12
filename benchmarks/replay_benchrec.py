#!/usr/bin/env python3
"""Replay the local BenchRec evaluation set and score Phase 3 match results."""

from __future__ import annotations

import argparse
import asyncio
import csv
import json
import os
import sys
import time
from collections import defaultdict
from datetime import date, datetime, timezone
from pathlib import Path
from typing import Any

import httpx
import psycopg


ROOT = Path(__file__).resolve().parents[1]
DEFAULT_DATA_DIR = ROOT / "data" / "bench_rec"
INGEST_PATH = "/api/v1/ingest/event"
DATABASE_URL = os.environ.get(
    "BENCHMARK_DATABASE_URL",
    "postgresql://reconiq_user:reconiq_password@localhost:5432/reconiq_db",
)

EVAL_COLUMNS = {
    "A_id",
    "A_allocation",
    "A_transactionType",
    "A_amount",
    "A_valueDate",
    "A_currencyCode",
    "A_account",
    "A_transactionReferences",
    "A_transactionAttributes",
    "B_id",
    "B_transactionType",
    "B_amount",
    "B_valueDate",
    "B_currencyCode",
    "B_account",
    "B_transactionReferences",
    "B_transactionAttributes",
}


def parse_args() -> argparse.Namespace:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--base-url", default="http://localhost:8080")
    parser.add_argument("--limit", type=int, help="Maximum number of events to replay")
    parser.add_argument("--concurrency", type=int, default=32)
    parser.add_argument("--evaluate-only", action="store_true")
    parser.add_argument("--data-dir", type=Path, default=DEFAULT_DATA_DIR)
    parser.add_argument("--database-url", default=DATABASE_URL)
    parser.add_argument("--settle-timeout", type=float, default=900.0)
    parser.add_argument("--settle-interval", type=float, default=2.0)
    args = parser.parse_args()
    if args.limit is not None and args.limit < 1:
        parser.error("--limit must be greater than zero")
    if args.concurrency < 1:
        parser.error("--concurrency must be greater than zero")
    if args.settle_timeout <= 0 or args.settle_interval <= 0:
        parser.error("--settle-timeout and --settle-interval must be positive")
    return args


def read_csv(path: Path, required_columns: set[str]) -> list[dict[str, str]]:
    if not path.is_file():
        raise FileNotFoundError(f"Required BenchRec file not found: {path}")
    with path.open("r", encoding="utf-8-sig", newline="") as stream:
        reader = csv.DictReader(stream)
        missing = required_columns.difference(reader.fieldnames or [])
        if missing:
            raise ValueError(
                f"{path.name} is missing expected columns: {', '.join(sorted(missing))}"
            )
        return list(reader)


def iso_timestamp(value: str, column: str) -> str:
    text = value.strip()
    if not text:
        raise ValueError(f"{column} is blank for a populated BenchRec transaction")
    parsed_date = date.fromisoformat(text)
    return datetime.combine(parsed_date, datetime.min.time(), timezone.utc).isoformat().replace(
        "+00:00", "Z"
    )


def side_event(row: dict[str, str], side: str) -> dict[str, Any]:
    transaction_id = row[f"{side}_id"].strip()
    if not transaction_id:
        raise ValueError(f"Cannot create a Side {side} event without {side}_id")

    source = "PAYMENT_GATEWAY" if side == "A" else "BANK"
    date_column = f"{side}_valueDate"
    event_timestamp = iso_timestamp(row[date_column], date_column)
    amount_text = row[f"{side}_amount"].strip()
    currency = row[f"{side}_currencyCode"].strip()
    if not amount_text or not currency:
        raise ValueError(
            f"{side}_amount and {side}_currencyCode are required for transaction {transaction_id}"
        )

    reference = row[f"{side}_transactionReferences"].strip()
    account = row[f"{side}_account"].strip()
    attributes = row[f"{side}_transactionAttributes"].strip()
    return {
        "event_id": f"benchrec-eval-{side}-{transaction_id}",
        "event_type": "transaction.created" if side == "A" else "settlement.posted",
        "source": source,
        "event_timestamp": event_timestamp,
        "data": {
            "transaction": {
                "transaction_id": transaction_id,
                "reference_id": reference[:100] or None,
                "amount": {"value": float(amount_text), "currency": currency},
                "timestamp": event_timestamp,
                "status": "SUCCESS" if side == "A" else "SETTLED",
                "merchant_id": account or None,
                "customer_id": None,
                "transaction_type": row[f"{side}_transactionType"].strip() or (
                    "PAYMENT" if side == "A" else "SETTLEMENT"
                ),
                "settlement_id": None,
                "description": attributes or None,
            }
        },
    }


def load_benchmark(
    data_dir: Path,
    limit: int | None,
) -> tuple[list[dict[str, Any]], set[tuple[str, str]]]:
    eval_rows = read_csv(data_dir / "BenchRec_cash_v1.0_eval.csv", EVAL_COLUMNS)
    solution_rows = read_csv(
        data_dir / "BenchRec_cash_v1.0_solution.csv",
        {"B_id", "targetAllocation"},
    )

    solution_by_bank_id: dict[str, str] = {}
    for row in solution_rows:
        bank_id = row["B_id"].strip()
        allocation = row["targetAllocation"].strip()
        if bank_id in solution_by_bank_id and solution_by_bank_id[bank_id] != allocation:
            raise ValueError(f"Conflicting ground-truth labels for BenchRec B_id {bank_id}")
        solution_by_bank_id[bank_id] = allocation

    events_by_side: dict[str, list[dict[str, Any]]] = {"A": [], "B": []}
    allocation_to_ledger_events: dict[str, list[str]] = defaultdict(list)
    bank_event_allocations: dict[str, str] = {}
    for row in eval_rows:
        if row["A_id"].strip():
            event = side_event(row, "A")
            events_by_side["A"].append(event)
            allocation = row["A_allocation"].strip()
            if allocation:
                allocation_to_ledger_events[allocation].append(event["event_id"])
        if row["B_id"].strip():
            event = side_event(row, "B")
            events_by_side["B"].append(event)
            bank_id = row["B_id"].strip()
            if bank_id in solution_by_bank_id:
                bank_event_allocations[event["event_id"]] = solution_by_bank_id[bank_id]

    events: list[dict[str, Any]] = []
    for index in range(max(map(len, events_by_side.values()), default=0)):
        for side in ("A", "B"):
            if index < len(events_by_side[side]):
                events.append(events_by_side[side][index])
    if limit is not None:
        events = events[:limit]

    included_event_ids = {event["event_id"] for event in events}
    expected_pairs: set[tuple[str, str]] = set()
    for bank_event_id, allocation in bank_event_allocations.items():
        if bank_event_id not in included_event_ids or not allocation:
            continue
        for ledger_event_id in allocation_to_ledger_events.get(allocation, []):
            if ledger_event_id in included_event_ids:
                expected_pairs.add((ledger_event_id, bank_event_id))
    return events, expected_pairs


async def send_events(
    events: list[dict[str, Any]], base_url: str, concurrency: int
) -> tuple[list[float], int, int, list[str]]:
    latencies_ms: list[float] = []
    duplicate_count = 0
    failed_count = 0
    failures: list[str] = []
    limits = httpx.Limits(
        max_connections=concurrency,
        max_keepalive_connections=concurrency,
    )
    timeout = httpx.Timeout(30.0)
    semaphore = asyncio.Semaphore(concurrency)

    async with httpx.AsyncClient(limits=limits, timeout=timeout) as client:
        async def send_event(event: dict[str, Any]) -> None:
            nonlocal duplicate_count, failed_count
            async with semaphore:
                started = time.perf_counter()
                try:
                    response = await client.post(
                        base_url.rstrip("/") + INGEST_PATH,
                        json=event,
                    )
                    latencies_ms.append((time.perf_counter() - started) * 1000)
                    if 200 <= response.status_code < 300:
                        return
                    if response.status_code == 409:
                        duplicate_count += 1
                        return
                    failed_count += 1
                    if len(failures) < 10:
                        failures.append(
                            f"{event['event_id']}: HTTP {response.status_code}: "
                            f"{response.text[:300]}"
                        )
                except httpx.HTTPError as error:
                    latencies_ms.append((time.perf_counter() - started) * 1000)
                    failed_count += 1
                    if len(failures) < 10:
                        failures.append(f"{event['event_id']}: {error}")

        await asyncio.gather(*(send_event(event) for event in events))
    return latencies_ms, duplicate_count, failed_count, failures


def processed_event_count(
    connection: psycopg.Connection[Any], event_ids: list[str]
) -> int:
    if not event_ids:
        return 0
    row = connection.execute(
        """
        SELECT count(DISTINCT event_id)
        FROM (
            SELECT gateway_event_id AS event_id
            FROM reconciliation.match_results
            WHERE gateway_event_id = ANY(%s)
            UNION
            SELECT bank_event_id AS event_id
            FROM reconciliation.match_results
            WHERE bank_event_id = ANY(%s)
        ) AS processed
        """,
        (event_ids, event_ids),
    ).fetchone()
    return int(row[0])


def wait_for_processing(
    connection: psycopg.Connection[Any],
    event_ids: list[str],
    timeout_seconds: float,
    interval_seconds: float,
) -> int:
    deadline = time.monotonic() + timeout_seconds
    while True:
        count = processed_event_count(connection, event_ids)
        if count == len(event_ids):
            return count
        if time.monotonic() >= deadline:
            raise TimeoutError(
                f"Phase 3 processed {count}/{len(event_ids)} events before the settle timeout"
            )
        time.sleep(interval_seconds)


def percentile(values: list[float], fraction: float) -> float | None:
    if not values:
        return None
    ordered = sorted(values)
    position = (len(ordered) - 1) * fraction
    lower = int(position)
    upper = min(lower + 1, len(ordered) - 1)
    weight = position - lower
    return ordered[lower] * (1 - weight) + ordered[upper] * weight


def pair_metrics(
    predicted: set[tuple[str, str]], expected: set[tuple[str, str]]
) -> dict[str, float | int]:
    true_positives = len(predicted & expected)
    precision = true_positives / len(predicted) if predicted else 0.0
    recall = true_positives / len(expected) if expected else 0.0
    f1 = (
        2 * precision * recall / (precision + recall)
        if precision + recall
        else 0.0
    )
    return {
        "true_positives": true_positives,
        "predicted_matches": len(predicted),
        "ground_truth_matches": len(expected),
        "precision": precision,
        "recall": recall,
        "f1_score": f1,
    }


def evaluate(
    connection: psycopg.Connection[Any],
    events: list[dict[str, Any]],
    expected_pairs: set[tuple[str, str]],
    latencies_ms: list[float],
    duplicate_count: int,
    failed_count: int,
    elapsed_seconds: float | None,
    evaluate_only: bool,
) -> dict[str, Any]:
    gateway_ids = [
        event["event_id"]
        for event in events
        if event["source"] == "PAYMENT_GATEWAY"
    ]
    bank_ids = [event["event_id"] for event in events if event["source"] == "BANK"]
    if gateway_ids and bank_ids:
        rows = connection.execute(
            """
            SELECT gateway_event_id, bank_event_id, match_strategy
            FROM reconciliation.match_results
            WHERE gateway_event_id = ANY(%s)
              AND bank_event_id = ANY(%s)
              AND status IN ('MATCHED', 'MATCHED_WITH_DIFFERENCE')
            """,
            (gateway_ids, bank_ids),
        ).fetchall()
    else:
        rows = []

    predicted: set[tuple[str, str]] = set()
    strategies: dict[tuple[str, str], set[str]] = defaultdict(set)
    for gateway_event_id, bank_event_id, strategy in rows:
        pair = (gateway_event_id, bank_event_id)
        predicted.add(pair)
        strategies[pair].add((strategy or "").upper())

    exact_pairs = {pair for pair, values in strategies.items() if "EXACT" in values}
    fuzzy_pairs = {pair for pair, values in strategies.items() if "FUZZY" in values}
    all_strategies: dict[str, int] = defaultdict(int)
    for values in strategies.values():
        for strategy in values:
            all_strategies[strategy] += 1

    elapsed = elapsed_seconds
    summary = {
        "dataset": "BenchRec_cash_v1.0_eval.csv",
        "events": len(events),
        "events_processed": processed_event_count(
            connection, [event["event_id"] for event in events]
        ),
        "ground_truth_pair_source": "BenchRec_cash_v1.0_solution.csv targetAllocation matched to A_allocation",
        "evaluate_only": evaluate_only,
        "http": {
            "requests": len(latencies_ms),
            "duplicate_event_responses": duplicate_count,
            "failed_requests": failed_count,
            "latency_ms": {
                "p50": percentile(latencies_ms, 0.50),
                "p95": percentile(latencies_ms, 0.95),
                "p99": percentile(latencies_ms, 0.99),
            },
        },
        "elapsed_seconds": elapsed,
        "end_to_end_events_per_second": (
            len(events) / elapsed if elapsed and elapsed > 0 else None
        ),
        "overall": pair_metrics(predicted, expected_pairs),
        "match_strategy_breakdown": {
            "EXACT": {
                **pair_metrics(exact_pairs, expected_pairs),
                "strategy_match_count": all_strategies.get("EXACT", 0),
            },
            "FUZZY": {
                **pair_metrics(fuzzy_pairs, expected_pairs),
                "strategy_match_count": all_strategies.get("FUZZY", 0),
            },
            "other_predicted_matches": sum(
                count for strategy, count in all_strategies.items()
                if strategy not in {"EXACT", "FUZZY"}
            ),
        },
    }
    return summary


def main() -> int:
    args = parse_args()
    events, expected_pairs = load_benchmark(args.data_dir, args.limit)
    if not events:
        raise ValueError("No BenchRec evaluation events were found")

    started = time.monotonic()
    latencies_ms: list[float] = []
    duplicate_count = 0
    failed_count = 0
    if not args.evaluate_only:
        (
            latencies_ms,
            duplicate_count,
            failed_count,
            failures,
        ) = asyncio.run(send_events(events, args.base_url, args.concurrency))
        if failures:
            print("Ingestion request failures:", file=sys.stderr)
            for failure in failures:
                print(f"  {failure}", file=sys.stderr)
            raise RuntimeError(
                f"{failed_count} ingestion request(s) failed; see errors above"
            )

    event_ids = [event["event_id"] for event in events]
    with psycopg.connect(args.database_url) as connection:
        if args.evaluate_only:
            processed = processed_event_count(connection, event_ids)
            if processed != len(event_ids):
                raise RuntimeError(
                    f"--evaluate-only found {processed}/{len(event_ids)} processed events; "
                    "replay this dataset first"
                )
        else:
            wait_for_processing(
                connection,
                event_ids,
                args.settle_timeout,
                args.settle_interval,
            )
        elapsed = time.monotonic() - started
        summary = evaluate(
            connection,
            events,
            expected_pairs,
            latencies_ms,
            duplicate_count,
            failed_count,
            elapsed,
            args.evaluate_only,
        )

    results_path = ROOT / "benchmarks" / "results" / "benchrec_eval.json"
    results_path.parent.mkdir(parents=True, exist_ok=True)
    results_path.write_text(json.dumps(summary, indent=2) + "\n", encoding="utf-8")
    print(json.dumps(summary, indent=2))
    print(f"Saved results to {results_path}")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
