
package com.reconciliation.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.reconciliation.model.MatchingResult;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.math.BigDecimal;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

public class PhaseThreeCaseClient {

    private static final Logger log =
            LoggerFactory.getLogger(PhaseThreeCaseClient.class);

    private final HttpClient httpClient;
    private final ObjectMapper objectMapper;
    private final String caseServiceUrl;

    public PhaseThreeCaseClient() {
        this(
                System.getenv().getOrDefault(
                        "RESOLUTION_SERVICE_URL",
                        "http://localhost:8085"
                )
        );
    }

    public PhaseThreeCaseClient(String caseServiceUrl) {
        this.caseServiceUrl = caseServiceUrl.replaceAll("/+$", "");
        this.httpClient = HttpClient.newBuilder()
                .connectTimeout(java.time.Duration.ofSeconds(5))
                .build();
        this.objectMapper = new ObjectMapper();
    }

    /**
     * Submits an unmatched reconciliation result to Phase 5.
     *
     * @return true when the case was created or already exists;
     *         false when the request could not be completed.
     */
    public boolean createCase(MatchingResult result) {

        if (result == null || !"UNMATCHED".equals(result.getStatus())) {
            return false;
        }

        List<String> transactionIds = new ArrayList<>();

        addIfPresent(transactionIds, result.getGatewayTransactionId());
        addIfPresent(transactionIds, result.getBankTransactionId());

        if (transactionIds.isEmpty()) {
            log.warn(
                    "Cannot create Phase 5 case: unmatched result has no transaction IDs"
            );
            return false;
        }

        Map<String, Object> requestBody = new LinkedHashMap<>();
        requestBody.put("caseId", createCaseId(transactionIds));
        requestBody.put("transactionIds", transactionIds);
        requestBody.put(
                "discrepancyAmount",
                BigDecimal.valueOf(Math.abs(result.getAmountDifference()))
                        .setScale(2, java.math.RoundingMode.HALF_UP)
        );
        requestBody.put("anomalyScore", BigDecimal.ZERO);
        requestBody.put("anomalyFeatures", null);
        requestBody.put("sourcePhase", "PHASE_3");

        try {
            String json = objectMapper.writeValueAsString(requestBody);

            HttpRequest request = HttpRequest.newBuilder()
                    .uri(URI.create(caseServiceUrl + "/api/v1/cases"))
                    .timeout(java.time.Duration.ofSeconds(10))
                    .header("Content-Type", "application/json")
                    .POST(HttpRequest.BodyPublishers.ofString(
                            json,
                            StandardCharsets.UTF_8
                    ))
                    .build();

            HttpResponse<String> response = httpClient.send(
                    request,
                    HttpResponse.BodyHandlers.ofString()
            );

            if (response.statusCode() == 201) {
                log.info(
                        "Created Phase 5 case for unmatched transactions {}",
                        transactionIds
                );
                return true;
            }

            if (response.statusCode() == 409) {
                log.info(
                        "Phase 5 case already exists for transactions {}",
                        transactionIds
                );
                return true;
            }

            log.error(
                    "Phase 5 case creation failed. HTTP {}: {}",
                    response.statusCode(),
                    response.body()
            );
            return false;

        } catch (Exception exception) {
            log.error(
                    "Could not submit unmatched transactions {} to Phase 5: {}",
                    transactionIds,
                    exception.getMessage(),
                    exception
            );
            return false;
        }
    }

    private static void addIfPresent(List<String> ids, String value) {
        if (value == null || value.isBlank()) {
            return;
        }

        for (String id : value.split(",")) {
            String trimmed = id.trim();
            if (!trimmed.isEmpty() && !ids.contains(trimmed)) {
                ids.add(trimmed);
            }
        }
    }

    private static String createCaseId(List<String> transactionIds) {
        try {
            String source = String.join("|", transactionIds);
            byte[] hash = MessageDigest.getInstance("SHA-256")
                    .digest(source.getBytes(StandardCharsets.UTF_8));

            return "CASE-P3-" + HexFormat.of().formatHex(hash, 0, 12);
        } catch (Exception exception) {
            throw new IllegalStateException(
                    "Unable to generate deterministic Phase 3 case ID",
                    exception
            );
        }
    }
}
