package com.reconiq.reporting.review;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Duration;
import java.time.Instant;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.reconiq.reporting.common.Available;
import com.reconiq.reporting.common.PageParams;
import com.reconiq.reporting.common.PageResult;
import com.reconiq.reporting.common.UnavailableReason;
import com.reconiq.reporting.common.UpstreamException;
import com.reconiq.reporting.investigations.EvidenceView;
import com.reconiq.reporting.investigations.InvestigationDetail;
import com.reconiq.reporting.investigations.InvestigationRepository;
import com.reconiq.reporting.investigations.StoredResult;

/** Proxies Phase 5 review operations and enriches the queue from investigation.cases. */
@Service
public class ReviewService {

    private static final List<String> TIME_FIELDS = List.of(
            "waitingSince", "pendingSince", "createdAt", "receivedAt", "updatedAt", "transitionedAt");

    private final Phase5Client phase5;
    private final InvestigationRepository investigations;
    private final AuditClient audit;
    private final ObjectMapper mapper;
    private final String pendingState;

    public ReviewService(
            Phase5Client phase5,
            InvestigationRepository investigations,
            AuditClient audit,
            ObjectMapper mapper,
            @Value("${reporting.phase5.list-state:PENDING_REVIEW}") String pendingState) {
        this.phase5 = phase5;
        this.investigations = investigations;
        this.audit = audit;
        this.mapper = mapper;
        this.pendingState = pendingState;
    }

    public Object queue(PageParams page) {
        JsonNode body;
        try {
            body = phase5.listPendingReview();
        } catch (Phase5ListMissingException e) {
            return Available.unavailable(UnavailableReason.PHASE5_LIST_MISSING);
        }
        List<JsonNode> workflows = extractItems(body);
        boolean alreadyPaged = body != null && body.isObject() && body.has("items") && body.has("total");
        List<Map<String, Object>> enriched = new ArrayList<>();
        for (JsonNode workflow : workflows) {
            // Phase 5's GET /api/v1/cases returns every case and ignores ?state=, so keep only the waiting ones.
            if (!alreadyPaged && !isPending(workflow)) {
                continue;
            }
            enriched.add(enrich(workflow));
        }
        if (!alreadyPaged) {
            enriched.sort(oldestFirst());
            int from = (int) Math.min(page.offset(), enriched.size());
            int to = Math.min(from + page.size(), enriched.size());
            return new PageResult<>(enriched.subList(from, to), page.page(), page.size(), enriched.size());
        }
        int responsePage = body.has("page") ? body.get("page").asInt(page.page()) : page.page();
        int responseSize = body.has("size") ? body.get("size").asInt(page.size()) : page.size();
        long total = body.get("total").asLong(enriched.size());
        return new PageResult<>(enriched, responsePage, responseSize, total);
    }

    public JsonNode history(String caseId) {
        return phase5.history(caseId);
    }

    public JsonNode approve(String caseId, String reviewer, JsonNode body) {
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("reviewerId", reviewer);
        payload.put("action", textOrNull(body, "action"));
        payload.put("notes", textOrNull(body, "notes"));
        JsonNode snapshot = phase5.approve(caseId, payload);
        audit.recordSuccessfulReview("APPROVE", caseId, reviewer);
        return snapshot;
    }

    public JsonNode reject(String caseId, String reviewer, JsonNode body) {
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("reviewerId", reviewer);
        payload.put("notes", textOrNull(body, "notes"));
        payload.put("closeImmediately", body != null && body.path("closeImmediately").asBoolean(false));
        JsonNode snapshot = phase5.reject(caseId, payload);
        audit.recordSuccessfulReview("REJECT", caseId, reviewer);
        return snapshot;
    }

    public JsonNode reopen(String caseId, String reviewer, JsonNode body) {
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("actor", reviewer);
        payload.put("reason", textOrNull(body, "reason"));
        JsonNode snapshot = phase5.reopen(caseId, payload);
        audit.recordSuccessfulReview("REOPEN", caseId, reviewer);
        return snapshot;
    }

    private Map<String, Object> enrich(JsonNode workflow) {
        Map<String, Object> item = new LinkedHashMap<>();
        if (workflow != null && workflow.isObject()) {
            workflow.properties().forEach(entry -> item.put(entry.getKey(), mapper.convertValue(entry.getValue(), Object.class)));
        }
        String caseId = caseIdOf(workflow);
        if (caseId != null && !item.containsKey("caseId")) {
            item.put("caseId", caseId);
        }
        if (!item.containsKey("discrepancy")) {
            Object discrepancy = discrepancyOf(item);
            if (discrepancy != null) {
                item.put("discrepancy", discrepancy);
            }
        }
        if (!item.containsKey("waitingSeconds")) {
            Instant since = timestampOf(workflow);
            if (since == null) {
                since = pendingSinceFromHistory(caseId);
                if (since != null) {
                    item.put("pendingSince", since.toString());
                }
            }
            if (since != null) {
                item.put("waitingSeconds", Math.max(Duration.between(since, Instant.now()).getSeconds(), 0));
            }
        }
        StoredResult result = investigationResult(caseId);
        if (result == null) {
            item.put("rootCause", null);
            item.put("citedEvidence", null);
        } else {
            item.put("rootCause", result.rootCause());
            item.put("citedEvidence", evidence(result.citedEvidence()));
        }
        return item;
    }

    private StoredResult investigationResult(String caseId) {
        if (caseId == null || caseId.isBlank()) {
            return null;
        }
        return investigations.find(caseId).map(InvestigationDetail::result).orElse(null);
    }

    private static List<Map<String, String>> evidence(List<EvidenceView> cited) {
        if (cited == null) {
            return null;
        }
        List<Map<String, String>> items = new ArrayList<>();
        for (EvidenceView view : cited) {
            Map<String, String> row = new LinkedHashMap<>();
            row.put("kind", view.kind());
            row.put("refId", view.refId());
            items.add(row);
        }
        return items;
    }

    private static String caseIdOf(JsonNode workflow) {
        if (workflow == null) {
            return null;
        }
        if (workflow.hasNonNull("caseId")) {
            return workflow.get("caseId").asText();
        }
        if (workflow.hasNonNull("case_id")) {
            return workflow.get("case_id").asText();
        }
        return null;
    }

    private static Object discrepancyOf(Map<String, Object> item) {
        Object amount = item.get("discrepancyAmount");
        Object currency = item.get("currency");
        if (amount == null || currency == null) {
            return null;
        }
        try {
            BigDecimal value = new BigDecimal(amount.toString());
            Map<String, String> money = new LinkedHashMap<>();
            money.put("value", value.setScale(2, RoundingMode.HALF_UP).toPlainString());
            money.put("currency", currency.toString());
            return money;
        } catch (NumberFormatException e) {
            return null;
        }
    }

    /** A list item counts as waiting when it has no state field, or its state is the configured pending state. */
    private boolean isPending(JsonNode workflow) {
        if (workflow == null || !workflow.hasNonNull("state")) {
            return true;
        }
        return pendingState.equalsIgnoreCase(workflow.get("state").asText());
    }

    /**
     * Phase 5's case list carries no timestamps. Its history does: the latest transition into the pending
     * state is when the case started waiting. Any failure here leaves the age unknown instead of failing
     * the whole queue.
     */
    private Instant pendingSinceFromHistory(String caseId) {
        if (caseId == null || caseId.isBlank()) {
            return null;
        }
        JsonNode history;
        try {
            history = phase5.history(caseId);
        } catch (RuntimeException e) {
            return null;
        }
        if (history == null || !history.path("auditEntries").isArray()) {
            return null;
        }
        Instant latest = null;
        for (JsonNode entry : history.path("auditEntries")) {
            if (!pendingState.equalsIgnoreCase(entry.path("toState").asText()) || !entry.hasNonNull("transitionedAt")) {
                continue;
            }
            try {
                Instant at = Instant.parse(entry.get("transitionedAt").asText());
                if (latest == null || at.isAfter(latest)) {
                    latest = at;
                }
            } catch (DateTimeParseException ignored) {
                // Skip a timestamp that cannot be read.
            }
        }
        return latest;
    }

    private static Instant timestampOf(JsonNode workflow) {
        if (workflow == null) {
            return null;
        }
        for (String field : TIME_FIELDS) {
            if (workflow.hasNonNull(field)) {
                try {
                    return Instant.parse(workflow.get(field).asText());
                } catch (DateTimeParseException ignored) {
                    // Try the next known timestamp field.
                }
            }
        }
        return null;
    }

    private static Comparator<Map<String, Object>> oldestFirst() {
        return Comparator
                .comparing((Map<String, Object> item) -> timestampValue(item), Comparator.nullsLast(Comparator.naturalOrder()))
                .thenComparing(item -> String.valueOf(item.getOrDefault("caseId", "")));
    }

    private static Instant timestampValue(Map<String, Object> item) {
        for (String field : TIME_FIELDS) {
            Object value = item.get(field);
            if (value != null) {
                try {
                    return Instant.parse(value.toString());
                } catch (DateTimeParseException ignored) {
                    // Try the next known timestamp field.
                }
            }
        }
        return null;
    }

    private List<JsonNode> extractItems(JsonNode body) {
        if (body == null || body.isNull()) {
            throw new UpstreamException(HttpStatus.BAD_GATEWAY, "Phase 5 list response could not be read");
        }
        if (body.isArray()) {
            return asList(body);
        }
        for (String key : List.of("items", "content", "cases", "workflows")) {
            JsonNode node = body.get(key);
            if (node != null && node.isArray()) {
                return asList(node);
            }
        }
        throw new UpstreamException(HttpStatus.BAD_GATEWAY, "Phase 5 list response could not be read");
    }

    private static List<JsonNode> asList(JsonNode array) {
        List<JsonNode> items = new ArrayList<>();
        array.forEach(items::add);
        return items;
    }

    private static String textOrNull(JsonNode body, String field) {
        if (body == null || !body.has(field) || body.get(field).isNull()) {
            return null;
        }
        return body.get(field).asText();
    }
}
