import hashlib
import json

import psycopg
from fastapi import HTTPException
from psycopg.types.json import Json

from app.contracts import InvestigationRequest

# Intake row only: saved as RECEIVED for the worker (app/jobs.py) to claim.
# The lifecycle columns after received_at belong to the worker; existing tables gain them at startup.
SCHEMA_SQL = """
CREATE SCHEMA IF NOT EXISTS investigation;

CREATE TABLE IF NOT EXISTS investigation.cases (
    case_id text PRIMARY KEY,
    source_phase text NOT NULL,
    transaction_ids jsonb NOT NULL,
    context jsonb NOT NULL,
    content_hash text NOT NULL,
    status text NOT NULL,
    received_at timestamptz NOT NULL DEFAULT now(),
    pickup_count integer NOT NULL DEFAULT 0,
    result jsonb,
    failure_reason text,
    finished_at timestamptz,
    updated_at timestamptz NOT NULL DEFAULT now(),
    delivery_attempts integer NOT NULL DEFAULT 0,
    next_delivery_at timestamptz,
    last_error text,
    delivered_at timestamptz,
    reopen_count integer NOT NULL DEFAULT 0
);
"""


def content_hash(request: InvestigationRequest) -> str:
    """reopen_count is left out: it is compared on its own, and stored hashes stay valid."""
    payload = {
        "case_id": request.case_id,
        "source_phase": request.source_phase,
        "transaction_ids": request.transaction_ids,
        "context": request.context,
    }
    raw = json.dumps(payload, sort_keys=True, separators=(",", ":"))
    return hashlib.sha256(raw.encode("utf-8")).hexdigest()


def ensure_schema(conn: psycopg.Connection) -> None:
    conn.execute(SCHEMA_SQL)


def accept_request(conn: psycopg.Connection, request: InvestigationRequest) -> str:
    """Persist the request, then return accepted or already_received.

    Same case_id with different content raises HTTP 409.
    A higher reopen_count than the stored one replaces the request and its result, and is accepted.
    A lower one is a late resend from before the case was reopened: already_received.
    The table must already exist (see ensure_schema).
    """
    digest = content_hash(request)
    inserted = conn.execute(
        """
        INSERT INTO investigation.cases
            (case_id, source_phase, transaction_ids, context, content_hash, status, reopen_count)
        VALUES (%s, %s, %s, %s, %s, 'RECEIVED', %s)
        ON CONFLICT (case_id) DO NOTHING
        """,
        (
            request.case_id,
            request.source_phase,
            Json(request.transaction_ids),
            Json(request.context),
            digest,
            request.reopen_count,
        ),
    )
    if inserted.rowcount == 1:
        return "accepted"

    stored_digest, stored_reopen_count = conn.execute(
        "SELECT content_hash, reopen_count FROM investigation.cases WHERE case_id = %s FOR UPDATE",
        (request.case_id,),
    ).fetchone()
    if request.reopen_count > stored_reopen_count:
        _start_again(conn, request, digest)
        return "accepted"
    if request.reopen_count < stored_reopen_count or stored_digest == digest:
        return "already_received"
    raise HTTPException(status_code=409, detail="CASE_ID_CONFLICT")


def _start_again(conn: psycopg.Connection, request: InvestigationRequest, digest: str) -> None:
    """Put the case back as RECEIVED without its old result, which also stops that result being sent again."""
    conn.execute(
        """
        UPDATE investigation.cases
        SET source_phase = %s, transaction_ids = %s, context = %s, content_hash = %s, reopen_count = %s,
            status = 'RECEIVED', received_at = now(), updated_at = now(), pickup_count = 0,
            result = NULL, failure_reason = NULL, finished_at = NULL,
            delivery_attempts = 0, next_delivery_at = NULL, last_error = NULL, delivered_at = NULL
        WHERE case_id = %s
        """,
        (
            request.source_phase,
            Json(request.transaction_ids),
            Json(request.context),
            digest,
            request.reopen_count,
            request.case_id,
        ),
    )
    # A reviewer rejected the old answer, so it must not guide this investigation or later ones.
    if conn.execute("SELECT to_regclass('investigation.past_cases')").fetchone()[0] is not None:
        conn.execute("DELETE FROM investigation.past_cases WHERE case_id = %s", (request.case_id,))
