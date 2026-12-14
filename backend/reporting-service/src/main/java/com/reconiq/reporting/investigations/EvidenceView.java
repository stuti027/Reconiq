package com.reconiq.reporting.investigations;

/** Contract 3.3. kind is "transaction" or "past_case". refId is the Phase 4 ref_id. */
public record EvidenceView(String kind, String refId) {
}
