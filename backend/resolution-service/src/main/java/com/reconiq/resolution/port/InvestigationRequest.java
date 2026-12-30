package com.reconiq.resolution.port;

import com.fasterxml.jackson.annotation.JsonProperty;

import java.util.List;
import java.util.Map;

/** The body Phase 4's {@code POST /investigate} takes. */
public record InvestigationRequest(
        @JsonProperty("case_id") String caseId,
        @JsonProperty("source_phase") String sourcePhase,
        @JsonProperty("transaction_ids") List<String> transactionIds,
        @JsonProperty("context") Map<String, Object> context,
        /** How often a reviewer has reopened the case. */
        @JsonProperty("reopen_count") int reopenCount) {
}
