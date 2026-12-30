-- How often a reviewer has reopened the case. Phase 4 investigates it again when the number goes up.
ALTER TABLE resolution.investigation_requests
    ADD COLUMN reopen_count INTEGER NOT NULL DEFAULT 0;

-- A case is only left INVESTIGATING after a reviewer reopened it. Until now Phase 4 was never told, so these are
-- sent now.
UPDATE resolution.investigation_requests r
SET reopen_count = 1, sent_at = NULL
FROM resolution.cases c
WHERE c.case_id = r.case_id AND c.state = 'INVESTIGATING';
