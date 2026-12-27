CREATE SCHEMA IF NOT EXISTS anomaly_detection;

CREATE TABLE IF NOT EXISTS anomaly_detection.anomaly_results (
    anomaly_id BIGSERIAL PRIMARY KEY,

    event_id TEXT NOT NULL
        REFERENCES normalization.canonical_transactions(event_id),

    anomaly_score DOUBLE PRECISION NOT NULL
        CHECK (anomaly_score >= 0 AND anomaly_score <= 1),

    is_anomaly BOOLEAN NOT NULL,

    detection_method TEXT NOT NULL,

    pattern_codes JSONB NOT NULL DEFAULT '[]'::jsonb,

    model_version TEXT,

    created_at TIMESTAMPTZ NOT NULL DEFAULT now(),

    CHECK (jsonb_typeof(pattern_codes) = 'array')
);

CREATE INDEX IF NOT EXISTS idx_anomaly_results_event
    ON anomaly_detection.anomaly_results (event_id);

CREATE INDEX IF NOT EXISTS idx_anomaly_results_created_at
    ON anomaly_detection.anomaly_results (created_at);

CREATE INDEX IF NOT EXISTS idx_anomaly_results_is_anomaly
    ON anomaly_detection.anomaly_results (is_anomaly);