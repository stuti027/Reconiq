#!/usr/bin/env python3
"""Smoke-test Phase 1 ingestion acceptance and PostgreSQL idempotency."""

from __future__ import annotations

import argparse
import asyncio
import csv
import os
import sys
from collections import Counter
from datetime import date, datetime, timezone
from pathlib import Path
from typing import Any

import httpx
import psycopg


ROOT = Path(__file__).resolve().parents[1]
DEFAULT_DATA_DIR = ROOT / "data" / "bench_rec"
INGEST_PATH = "/api/v1/ingest/event"
DEFAULT_DB_DSN = os.environ.get(
    "BENCHMARK_DATABASE_URL",
    "postgresql://reconiq_user:reconiq_password@localhost:5432/reconiq_db",
)


def parse_args() -> argparse.Namespace:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--base-url", default="http://localhost:8080")
    parser.add_argument("--db-dsn", default=DEFAULT_DB_DSN)
    parser.add_argument("--limit", type=int, default=10)
    parser.add_argument("--data-dir", type=Path, default=DEFAULT_DATA_DIR)
    parser.add_argument("--concurrency", type=int, default=32)
    args = parser.parse_args()
    if args.limit < 1:
        parser.error("--limit must be greater than zero")
    if args.concurrency < 1:
        parser.error("--concurrency must be greater than zero")
    return args


def iso_timestamp(value: str, column: str) -> str:
    text = value.strip()
    if not text:
        raise ValueError(f"{column} is blank for a populated BenchRec transaction")
    parsed_date = date.fromisoformat(text)
    return datetime.combine(parsed_date, datetime.min.time(), timezone.utc).isoformat().replace(
        "+00:00", "Z"
    )


def read_smoke_events(data_dir: Path, limit: int) -> list[dict[str, Any]]:
    required = {
        "A_id", "A_transactionType", "A_amount", "A_valueDate",
        "A_currencyCode", "A_account", "A_transactionReferences",
        "A_transactionAttributes", "B_id", "B_transactionType",
        "B_amount", "B_valueDate", "B_currencyCode", "B_account",
        "B_transactionReferences", "B_transactionAttributes",
    }
    eval_path = data_dir / "BenchRec_cash_v1.0_eval.csv"
    if not eval_path.is_file():
        raise FileNotFoundError(f"Required BenchRec file not found: {eval_path}")

    pairs: list[dict[str, Any]] = []
    with eval_path.open("r", encoding="utf-8-sig", newline="") as stream:
        reader = csv.DictReader(stream)
        missing = required.difference(reader.fieldnames or [])
        if missing:
            raise ValueError(
                f"{eval_path.name} is missing expected columns: {', '.join(sorted(missing))}"
            )
        for row in reader:
            for side in ("A", "B"):
                transaction_id = row[f"{side}_id"].strip()
                if not transaction_id:
                    continue
                source = "PAYMENT_GATEWAY" if side == "A" else "BANK"
                date_column = f"{side}_valueDate"
                event_timestamp = iso_timestamp(row[date_column], date_column)
                amount_text = row[f"{side}_amount"].strip()
                currency = row[f"{side}_currencyCode"].strip()
                if not amount_text or not currency:
                    raise ValueError(
                        f"{side}_amount and {side}_currencyCode are required for "
                        f"transaction {transaction_id}"
                    )
                reference = row[f"{side}_transactionReferences"].strip()
                account = row[f"{side}_account"].strip()
                attributes = row[f"{side}_transactionAttributes"].strip()
                pairs.append(
                    {
                        "event_id": f"benchrec-smoke-{side}-{transaction_id}",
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
                )
            if len([event for event in pairs if event["source"] == "PAYMENT_GATEWAY"]) >= limit:
                break

    gateway = [event for event in pairs if event["source"] == "PAYMENT_GATEWAY"][:limit]
    bank = [event for event in pairs if event["source"] == "BANK"][:limit]
    if len(gateway) != limit or len(bank) != limit:
        raise ValueError(
            f"BenchRec data has only {len(gateway)} gateway and {len(bank)} bank "
            f"events; requested {limit} pairs"
        )
    events: list[dict[str, Any]] = []
    for gateway_event, bank_event in zip(gateway, bank):
        events.extend((gateway_event, bank_event))
    return events


async def check_http(base_url: str) -> str:
    url = base_url.rstrip("/") + INGEST_PATH
    try:
        async with httpx.AsyncClient(timeout=10.0) as client:
            try:
                response = await client.get(base_url.rstrip("/") + "/actuator/health")
                if response.status_code < 500:
                    return "PASS"
            except httpx.HTTPError:
                pass
            response = await client.get(url)
            if response.status_code not in {404, 502, 503, 504}:
                return "PASS"
            return "FAIL"
    except httpx.HTTPError:
        return "FAIL"


def print_table(rows: list[list[str]]) -> None:
    widths = [max(len(row[index]) for row in rows) for index in range(len(rows[0]))]
    separator = "+-" + "-+-".join("-" * width for width in widths) + "-+"
    print(separator)
    for row in rows:
        print("| " + " | ".join(value.ljust(widths[index]) for index, value in enumerate(row)) + " |")
        if row is rows[0]:
            print(separator)
    print(separator)


async def post_events(
    events: list[dict[str, Any]], base_url: str, concurrency: int
) -> tuple[Counter[int], list[str]]:
    statuses: Counter[int] = Counter()
    failures: list[str] = []
    semaphore = asyncio.Semaphore(concurrency)

    async with httpx.AsyncClient(
        timeout=httpx.Timeout(30.0),
        limits=httpx.Limits(
            max_connections=concurrency,
            max_keepalive_connections=concurrency,
        ),
    ) as client:
        async def post_event(event: dict[str, Any]) -> None:
            async with semaphore:
                try:
                    response = await client.post(
                        base_url.rstrip("/") + INGEST_PATH,
                        json=event,
                    )
                    statuses[response.status_code] += 1
                    if response.status_code not in {200, 202, 409} and len(failures) < 10:
                        failures.append(
                            f"{event['event_id']}: HTTP {response.status_code}: "
                            f"{response.text[:300]}"
                        )
                except httpx.HTTPError as error:
                    statuses[0] += 1
                    if len(failures) < 10:
                        failures.append(f"{event['event_id']}: {error}")

        await asyncio.gather(*(post_event(event) for event in events))
    return statuses, failures


def main() -> int:
    args = parse_args()
    overall_pass = True
    table: list[list[str]] = [["Check", "Actual", "Required", "Result"]]

    http_status = asyncio.run(check_http(args.base_url))
    table.append(["Ingestion endpoint reachability", http_status, "PASS", http_status])
    if http_status != "PASS":
        print("FAIL: Phase 1 ingestion endpoint is not reachable at "
              f"{args.base_url}{INGEST_PATH}")
        print_table(table)
        return 1

    try:
        db_connection = psycopg.connect(args.db_dsn)
        db_connection.close()
        db_status = "PASS"
    except psycopg.Error as error:
        db_status = "FAIL"
        table.append(["PostgreSQL reachability", "FAIL", "PASS", "FAIL"])
        print(f"FAIL: PostgreSQL is not reachable with --db-dsn: {error}")
        print_table(table)
        return 1
    table.append(["PostgreSQL reachability", db_status, "PASS", db_status])

    try:
        events = read_smoke_events(args.data_dir, args.limit)
    except (OSError, ValueError) as error:
        print(f"FAIL: could not load BenchRec smoke data: {error}")
        print_table(table)
        return 1

    try:
        with psycopg.connect(args.db_dsn) as connection:
            connection.execute(
                "DELETE FROM ingestion.raw_transaction_events "
                "WHERE event_id LIKE 'benchrec-smoke-%'"
            )
            connection.commit()
    except psycopg.Error as error:
        print(f"FAIL: could not clean prior smoke rows: {error}")
        print_table(table)
        return 1

    first_statuses, first_failures = asyncio.run(
        post_events(events, args.base_url, args.concurrency)
    )
    first_total = sum(first_statuses.values())
    first_accepted = first_statuses[200] + first_statuses[202]
    first_bad_validation = first_statuses[400]
    first_pass = (
        first_total == len(events)
        and first_accepted == len(events)
        and first_bad_validation == 0
    )
    table.append([
        "First pass 200/202 acceptance",
        f"{first_accepted}/{len(events)}",
        f"{len(events)}/{len(events)}",
        "PASS" if first_pass else "FAIL",
    ])
    table.append([
        "First pass 400 validation errors",
        str(first_bad_validation),
        "0",
        "PASS" if first_bad_validation == 0 else "FAIL",
    ])
    overall_pass = overall_pass and first_pass

    second_statuses, second_failures = asyncio.run(
        post_events(events, args.base_url, args.concurrency)
    )
    second_conflicts = second_statuses[409]
    second_pass = (
        sum(second_statuses.values()) == len(events)
        and second_conflicts == len(events)
    )
    table.append([
        "Replay pass 409 conflicts",
        f"{second_conflicts}/{len(events)}",
        f"{len(events)}/{len(events)}",
        "PASS" if second_pass else "FAIL",
    ])
    overall_pass = overall_pass and second_pass

    try:
        with psycopg.connect(args.db_dsn) as connection:
            source_counts = dict(
                connection.execute(
                    """
                    SELECT source, count(*)
                    FROM ingestion.raw_transaction_events
                    WHERE event_id LIKE 'benchrec-smoke-%'
                    GROUP BY source
                    """
                ).fetchall()
            )
            gateway_count = int(source_counts.get("PAYMENT_GATEWAY", 0))
            bank_count = int(source_counts.get("BANK", 0))
            null_payload_count = int(connection.execute(
                """
                SELECT count(*)
                FROM ingestion.raw_transaction_events
                WHERE event_id LIKE 'benchrec-smoke-%'
                  AND raw_payload IS NULL
                """
            ).fetchone()[0])
            duplicate_count = int(connection.execute(
                """
                SELECT count(*)
                FROM (
                    SELECT event_id
                    FROM ingestion.raw_transaction_events
                    WHERE event_id LIKE 'benchrec-smoke-%'
                    GROUP BY event_id
                    HAVING count(*) > 1
                ) duplicates
                """
            ).fetchone()[0])
    except psycopg.Error as error:
        print(f"FAIL: PostgreSQL verification query failed: {error}")
        print_table(table)
        return 1

    gateway_pass = gateway_count == args.limit
    bank_pass = bank_count == args.limit
    payload_pass = null_payload_count == 0
    duplicate_pass = duplicate_count == 0
    table.append([
        "PAYMENT_GATEWAY rows",
        str(gateway_count),
        str(args.limit),
        "PASS" if gateway_pass else "FAIL",
    ])
    table.append([
        "BANK rows",
        str(bank_count),
        str(args.limit),
        "PASS" if bank_pass else "FAIL",
    ])
    table.append([
        "raw_payload non-null rows",
        str(args.limit * 2 - null_payload_count),
        str(args.limit * 2),
        "PASS" if payload_pass else "FAIL",
    ])
    table.append([
        "Duplicate event_id rows",
        str(duplicate_count),
        "0",
        "PASS" if duplicate_pass else "FAIL",
    ])
    overall_pass = (
        overall_pass
        and gateway_pass
        and bank_pass
        and payload_pass
        and duplicate_pass
    )

    print_table(table)
    if first_failures:
        print("First-pass HTTP failures:")
        for failure in first_failures:
            print(f"  {failure}")
    if second_failures:
        print("Replay-pass HTTP failures:")
        for failure in second_failures:
            print(f"  {failure}")
    print(f"\nOVERALL: {'PASS' if overall_pass else 'FAIL'}")
    return 0 if overall_pass else 1


if __name__ == "__main__":
    try:
        raise SystemExit(main())
    except KeyboardInterrupt:
        print("FAIL: interrupted by user", file=sys.stderr)
        raise SystemExit(130)
