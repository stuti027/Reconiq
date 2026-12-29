
package com.reconciliation.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.reconciliation.model.MatchingResult;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.math.BigDecimal;
import java.math.RoundingMode;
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
import java.util.TreeSet;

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

        if (caseServiceUrl == null || caseServiceUrl.isBlank()) {
            throw new IllegalArgumentException(
                    "Phase 5 service URL cannot be empty"
            );
        }

        this.caseServiceUrl =
                caseServiceUrl.replaceAll("/+$", "");

        this.httpClient = HttpClient.newBuilder()
                .connectTimeout(java.time.Duration.ofSeconds(5))
                .build();

        this.objectMapper = new ObjectMapper();
    }

    /**
     * Creates or confirms an existing Phase 5 case for an unmatched
     * transaction or settlement group.
     *
     * @return true if Phase 5 created the case or confirmed that the
     *         deterministic case already exists.
     */
    public boolean createCase(MatchingResult result) {

        if (result == null
                || !"UNMATCHED".equals(result.getStatus())) {
            return false;
        }

        List<String> transactionIds =
                extractTransactionIds(result);

        if (transactionIds.isEmpty()) {
            log.warn(
                    "Cannot create Phase 5 case because no transaction IDs were supplied"
            );
            return false;
        }

        String caseId = createCaseId(transactionIds);

        Map<String, Object> requestBody = new LinkedHashMap<>();
        requestBody.put("caseId", caseId);
        requestBody.put("transactionIds", transactionIds);
        requestBody.put(
                "discrepancyAmount",
                BigDecimal.valueOf(
                        Math.abs(result.getAmountDifference())
                ).setScale(2, RoundingMode.HALF_UP)
        );
        requestBody.put("anomalyScore", BigDecimal.ZERO);
        requestBody.put("anomalyFeatures", null);
        requestBody.put("sourcePhase", "PHASE_3");

        try {
            String json =
                    objectMapper.writeValueAsString(requestBody);

            HttpRequest request = HttpRequest.newBuilder()
                    .uri(URI.create(
                            caseServiceUrl + "/api/v1/cases"))
                    .timeout(java.time.Duration.ofSeconds(15))
                    .header("Content-Type", "application/json")
                    .POST(HttpRequest.BodyPublishers.ofString(
                            json,
                            StandardCharsets.UTF_8
                    ))
                    .build();

            HttpResponse<String> response =
                    httpClient.send(
                            request,
                            HttpResponse.BodyHandlers.ofString()
                    );

            int statusCode = response.statusCode();

            if (statusCode == 200 || statusCode == 201) {
                log.info(
                        "Phase 5 case {} created for transactions {}",
                        caseId,
                        transactionIds
                );
                return true;
            }

            if (statusCode == 409) {
                log.info(
                        "Phase 5 case {} already exists",
                        caseId
                );
                return true;
            }

            log.error(
                    "Phase 5 case creation failed. Case ID: {}, HTTP: {}, response: {}",
                    caseId,
                    statusCode,
                    response.body()
            );

            return false;

        } catch (InterruptedException exception) {

            Thread.currentThread().interrupt();

            log.error(
                    "Interrupted while submitting Phase 5 case {}",
                    caseId,
                    exception
            );

            return false;

        } catch (Exception exception) {

            log.error(
                    "Could not submit Phase 5 case {}",
                    caseId,
                    exception
            );

            return false;
        }
    }

    private List<String> extractTransactionIds(
            MatchingResult result) {

        TreeSet<String> ids = new TreeSet<>();

        addIds(ids, result.getGatewayTransactionId());
        addIds(ids, result.getBankTransactionId());

        return new ArrayList<>(ids);
    }

    private void addIds(
            TreeSet<String> ids,
            String transactionIds) {

        if (transactionIds == null || transactionIds.isBlank()) {
            return;
        }

        for (String transactionId : transactionIds.split(",")) {

            String trimmed = transactionId.trim();

            if (!trimmed.isEmpty()) {
                ids.add(trimmed);
            }
        }
    }

    private String createCaseId(List<String> transactionIds) {

        try {
            String source =
                    String.join("|", new TreeSet<>(transactionIds));

            byte[] hash = MessageDigest.getInstance("SHA-256")
                    .digest(source.getBytes(StandardCharsets.UTF_8));

            return "CASE-P3-"
                    + HexFormat.of().formatHex(hash, 0, 12);

        } catch (Exception exception) {
            throw new IllegalStateException(
                    "Unable to generate deterministic Phase 3 case ID",
                    exception
            );
        }
    }
}
