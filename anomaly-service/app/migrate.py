"""Applies db/migration to the database. Safe to run at every start, also on a database migrated by hand.

    python -m app.migrate

Fails when Phase 2's table does not exist yet, because anomaly results refer to it. In Docker the container then
restarts and tries again.
"""

from __future__ import annotations

from pathlib import Path

from sqlalchemy import Connection, text

from app.database import engine

MIGRATIONS = Path(__file__).resolve().parents[1] / "db" / "migration"

# Each script, and a query that is true once it has been applied.
STEPS = (
    (
        "V1__create_anomaly_results.sql",
        "SELECT to_regclass('anomaly_detection.anomaly_results') IS NOT NULL",
    ),
    (
        "V2__add_pattern_score.sql",
        "SELECT EXISTS (SELECT 1 FROM pg_constraint WHERE conname = 'chk_pattern_score_range'"
        " AND conrelid = to_regclass('anomaly_detection.anomaly_results'))",
    ),
)
# Any fixed number: only one instance migrates at a time.
LOCK_ID = 860_001


def migrate(connection: Connection) -> list[str]:
    """Apply the missing scripts in the caller's transaction and return their names."""
    connection.execute(text("SELECT pg_advisory_xact_lock(:id)"), {"id": LOCK_ID})
    if not connection.scalar(text("SELECT to_regclass('normalization.canonical_transactions') IS NOT NULL")):
        raise RuntimeError(
            "normalization.canonical_transactions does not exist yet. Start normalization-service (Phase 2) once."
        )
    applied = []
    for name, is_applied in STEPS:
        if not connection.scalar(text(is_applied)):
            connection.exec_driver_sql((MIGRATIONS / name).read_text(encoding="utf-8"))
            applied.append(name)
    return applied


if __name__ == "__main__":
    with engine.begin() as connection:
        print("anomaly migrations applied:", migrate(connection) or "none needed", flush=True)
