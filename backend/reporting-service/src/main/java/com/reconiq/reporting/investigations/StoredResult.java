package com.reconiq.reporting.investigations;

import java.time.Instant;
import java.util.List;

/** Contract 3.3 result object. Phase 4 stores these names in snake_case inside the result jsonb. */
public record StoredResult(
        String status,
        String rootCause,
        List<EvidenceView> citedEvidence,
        List<EvidenceView> examinedEvidence,
        String failureReason,
        int attempts,
        String model,
        Instant investigatedAt) {
}
