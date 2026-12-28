ALTER TABLE anomaly_detection.anomaly_results
    ALTER COLUMN anomaly_score DROP NOT NULL;

ALTER TABLE anomaly_detection.anomaly_results
    ADD COLUMN IF NOT EXISTS pattern_score DOUBLE PRECISION;

ALTER TABLE anomaly_detection.anomaly_results
    ADD CONSTRAINT chk_pattern_score_range
    CHECK (
        pattern_score IS NULL
        OR (pattern_score >= 0 AND pattern_score <= 4)
    );
