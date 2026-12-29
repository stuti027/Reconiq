
CREATE TABLE IF NOT EXISTS reconciliation.pending_reconciliations (
    event_id TEXT PRIMARY KEY,
    transaction_id TEXT NOT NULL,
    settlement_id TEXT,
    source TEXT NOT NULL,
    first_seen_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    finalize_after TIMESTAMPTZ NOT NULL,
    case_created BOOLEAN NOT NULL DEFAULT FALSE,
    finalized_at TIMESTAMPTZ,
    created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT now()
);

CREATE INDEX IF NOT EXISTS idx_pending_reconciliations_finalize_after
    ON reconciliation.pending_reconciliations (finalize_after)
    WHERE finalized_at IS NULL;

CREATE INDEX IF NOT EXISTS idx_pending_reconciliations_settlement_id
    ON reconciliation.pending_reconciliations (settlement_id)
    WHERE settlement_id IS NOT NULL;

CREATE INDEX IF NOT EXISTS idx_pending_reconciliations_transaction_id
    ON reconciliation.pending_reconciliations (transaction_id);
