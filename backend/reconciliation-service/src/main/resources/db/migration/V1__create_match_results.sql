CREATE SCHEMA IF NOT EXISTS reconciliation;

CREATE TABLE IF NOT EXISTS reconciliation.match_results (
    match_id BIGSERIAL PRIMARY KEY,
    gateway_event_id TEXT,
    bank_event_id TEXT,
    match_strategy TEXT NOT NULL,
    status TEXT NOT NULL,
    matched_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    CHECK (gateway_event_id IS NOT NULL OR bank_event_id IS NOT NULL)
);

CREATE UNIQUE INDEX IF NOT EXISTS uq_match_results_identity
    ON reconciliation.match_results (
        COALESCE(gateway_event_id, ''),
        COALESCE(bank_event_id, ''),
        match_strategy,
        status
    );

CREATE INDEX IF NOT EXISTS idx_match_results_gateway_event
    ON reconciliation.match_results (gateway_event_id);

CREATE INDEX IF NOT EXISTS idx_match_results_bank_event
    ON reconciliation.match_results (bank_event_id);
