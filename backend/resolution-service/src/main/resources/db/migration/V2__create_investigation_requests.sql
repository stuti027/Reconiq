-- What Phase 4 is asked to investigate, saved together with the case. sent_at stays empty until Phase 4 has
-- accepted the request, so a case created while Phase 4 is down is sent later.
CREATE TABLE resolution.investigation_requests (
    case_id VARCHAR(100) PRIMARY KEY,
    source_phase VARCHAR(20) NOT NULL,
    transaction_ids JSONB NOT NULL,
    context JSONB NOT NULL,
    requested_at TIMESTAMPTZ NOT NULL,
    sent_at TIMESTAMPTZ,

    CONSTRAINT fk_investigation_requests_case
        FOREIGN KEY (case_id)
        REFERENCES resolution.cases(case_id)
        ON DELETE CASCADE
);

CREATE INDEX idx_investigation_requests_unsent
    ON resolution.investigation_requests(requested_at)
    WHERE sent_at IS NULL;

-- Cases from before this table. The ones still OPEN may never have reached Phase 4, so they are sent again.
-- Only Phase 3 uses the CASE-P3- prefix.
INSERT INTO resolution.investigation_requests
    (case_id, source_phase, transaction_ids, context, requested_at, sent_at)
SELECT c.case_id,
       s.source_phase,
       i.ids,
       jsonb_build_object(
           'source_phase', s.source_phase,
           'transaction_ids', i.ids,
           'discrepancy_amount', c.discrepancy_amount,
           'anomaly_score', c.anomaly_score),
       c.created_at,
       CASE WHEN c.state = 'OPEN' THEN NULL ELSE now() END
FROM resolution.cases c
CROSS JOIN LATERAL (
    SELECT CASE WHEN c.case_id LIKE 'CASE-P3-%' THEN 'PHASE_3' ELSE 'PHASE_6' END AS source_phase
) s
CROSS JOIN LATERAL (
    SELECT jsonb_agg(t.transaction_id ORDER BY t.position) AS ids
    FROM resolution.case_transaction_ids t
    WHERE t.case_id = c.case_id
) i
WHERE i.ids IS NOT NULL;
