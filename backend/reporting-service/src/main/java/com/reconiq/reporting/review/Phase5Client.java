package com.reconiq.reporting.review;

import java.util.Map;

import com.fasterxml.jackson.databind.JsonNode;

/** HTTP access to Phase 5 workflow endpoints. */
public interface Phase5Client {

    JsonNode listPendingReview();

    JsonNode history(String caseId);

    JsonNode approve(String caseId, Map<String, Object> body);

    JsonNode reject(String caseId, Map<String, Object> body);

    JsonNode reopen(String caseId, Map<String, Object> body);
}
