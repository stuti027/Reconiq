
CREATE SCHEMA IF NOT EXISTS resolution;

-- Main resolution case records
CREATE TABLE resolution.cases (
    case_id VARCHAR(100) PRIMARY KEY,
    state VARCHAR(30) NOT NULL,
    discrepancy_amount NUMERIC(18, 2) NOT NULL,
    anomaly_score NUMERIC(10, 6) NOT NULL,
    created_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP
);

-- A case can contain multiple canonical event IDs.
-- Keep their original order.
CREATE TABLE resolution.case_transaction_ids (
    case_id VARCHAR(100) NOT NULL,
    position INTEGER NOT NULL,
    transaction_id TEXT NOT NULL,

    CONSTRAINT fk_case_transaction_ids_case
        FOREIGN KEY (case_id)
        REFERENCES resolution.cases(case_id)
        ON DELETE CASCADE,

    CONSTRAINT pk_case_transaction_ids
        PRIMARY KEY (case_id, position)
);

-- Persistent, chronological workflow audit history.
CREATE TABLE resolution.workflow_history (
    history_id BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    case_id VARCHAR(100) NOT NULL,
    from_state VARCHAR(30),
    to_state VARCHAR(30) NOT NULL,
    action VARCHAR(40),
    actor VARCHAR(255),
    reason TEXT,
    transitioned_at TIMESTAMPTZ NOT NULL,

    CONSTRAINT fk_workflow_history_case
        FOREIGN KEY (case_id)
        REFERENCES resolution.cases(case_id)
        ON DELETE RESTRICT
);

CREATE INDEX idx_cases_state
    ON resolution.cases(state);

CREATE INDEX idx_case_transaction_ids_transaction
    ON resolution.case_transaction_ids(transaction_id);

CREATE INDEX idx_workflow_history_case_time
    ON resolution.workflow_history(case_id, transitioned_at, history_id);
