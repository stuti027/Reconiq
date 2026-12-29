-- Phase 4 tables, copied from ai-service: app/request_store.py (cases), app/jobs.py (index),
-- app/tools/similar_cases.py (past_cases), app/main.py (vector extension).
-- ai-service creates these itself on start-up; this copy is only for the reporting dev database.

CREATE EXTENSION IF NOT EXISTS vector;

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
    delivered_at timestamptz
);

CREATE INDEX IF NOT EXISTS cases_status_received_idx ON investigation.cases (status, received_at);

CREATE TABLE IF NOT EXISTS investigation.past_cases (
    case_id text PRIMARY KEY,
    transaction_ids jsonb NOT NULL,
    description_text text NOT NULL,
    root_cause text NOT NULL,
    embedding vector(768) NOT NULL,
    embedding_model text NOT NULL,
    created_at timestamptz NOT NULL DEFAULT now()
);
