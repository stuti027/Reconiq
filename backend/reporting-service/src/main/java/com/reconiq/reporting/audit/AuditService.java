package com.reconiq.reporting.audit;

import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.Map;

import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;

import com.fasterxml.jackson.databind.JsonNode;
import com.reconiq.reporting.common.BadRequestException;
import com.reconiq.reporting.common.CurrentUser;
import com.reconiq.reporting.common.ForbiddenException;
import com.reconiq.reporting.common.Role;
import com.reconiq.reporting.common.UpstreamException;

/**
 * Page 5 (part 7.3.1): the audit trail, read through Person B's governance-service (8.5 read, 8.6 verify).
 * Admin only here too, so a viewer gets 403 from this service before governance-service is even called.
 */
@Service
public class AuditService {

    /** Filters governance-service accepts (its README); anything else is not passed on. */
    static final String[] FILTERS = {"from", "to", "eventType", "actor", "source", "page", "size"};
    /** The summary pages through at most this many records (20 pages of 100). */
    static final int SUMMARY_LIMIT = 2000;
    private static final int SUMMARY_PAGE_SIZE = 100;

    private final GovernanceClient governance;
    private final CurrentUser currentUser;

    public AuditService(GovernanceClient governance, CurrentUser currentUser) {
        this.governance = governance;
        this.currentUser = currentUser;
    }

    /** One page of records, newest first: governance-service's body passed through unchanged. */
    public JsonNode records(Map<String, String> query) {
        requireAdmin();
        StringBuilder path = new StringBuilder("/api/admin/audit");
        String sep = "?";
        for (String name : FILTERS) {
            String value = query.get(name);
            if (value != null && !value.isBlank()) {
                path.append(sep).append(name).append('=').append(URLEncoder.encode(value.trim(), StandardCharsets.UTF_8));
                sep = "&";
            }
        }
        return ok(governance.get(path.toString()));
    }

    /** Runs governance-service's integrity check: {checked, passed, firstFailedId}. */
    public JsonNode verify() {
        requireAdmin();
        return ok(governance.post("/api/admin/audit/verify"));
    }

    /**
     * The Page 5 tiles: total records, approvals and rejections, and the newest record's time. governance-service
     * has no per-action count, so this pages through the records (newest first) up to {@link #SUMMARY_LIMIT}.
     */
    public Map<String, Object> summary() {
        requireAdmin();
        long approvals = 0;
        long rejections = 0;
        long counted = 0;
        long total = 0;
        String lastOccurredAt = null;
        for (int page = 0; page * SUMMARY_PAGE_SIZE < SUMMARY_LIMIT; page++) {
            JsonNode body = ok(governance.get("/api/admin/audit?page=" + page + "&size=" + SUMMARY_PAGE_SIZE));
            if (page == 0) {
                total = body.path("total").asLong();
                JsonNode first = body.path("items").path(0);
                lastOccurredAt = first.isMissingNode() ? null : first.path("occurredAt").asText(null);
            }
            JsonNode items = body.path("items");
            for (JsonNode item : items) {
                counted++;
                String action = item.path("action").asText("");
                if (action.equals("APPROVE")) {
                    approvals++;
                } else if (action.equals("REJECT")) {
                    rejections++;
                }
            }
            if (items.size() < SUMMARY_PAGE_SIZE) {
                break;
            }
        }
        Map<String, Object> summary = new LinkedHashMap<>();
        summary.put("total", total);
        summary.put("approvals", approvals);
        summary.put("rejections", rejections);
        summary.put("countedRecords", counted);
        summary.put("lastOccurredAt", lastOccurredAt);
        return summary;
    }

    private void requireAdmin() {
        if (currentUser.get().role() != Role.ADMIN) {
            throw new ForbiddenException("Only an admin can see the audit trail");
        }
    }

    /** governance-service's 2xx body, or its error mapped onto contract 1.6. */
    private static JsonNode ok(GovernanceClient.Reply reply) {
        int status = reply.status();
        if (status >= 200 && status < 300 && reply.body() != null) {
            return reply.body();
        }
        String message = reply.body() != null && reply.body().hasNonNull("error")
                ? reply.body().get("error").asText()
                : "The governance service answered HTTP " + status;
        if (status == 400) {
            throw new BadRequestException(message);
        }
        if (status == 401) {
            throw new UpstreamException(HttpStatus.UNAUTHORIZED, "Sign in to see the audit trail");
        }
        if (status == 403) {
            throw new ForbiddenException("Only an admin can see the audit trail");
        }
        throw new UpstreamException(HttpStatus.BAD_GATEWAY, message);
    }
}
