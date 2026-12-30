package com.reconiq.resolution.service;

import com.reconiq.resolution.api.dto.AnomalyFeatures;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.math.BigDecimal;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;

class AnomalyScoringClientTest {

    @Test
    void postsCanonicalFeaturesAndReadsTheModelScore() throws IOException {
        AtomicReference<String> requestBody = new AtomicReference<>();

        HttpServer server = HttpServer.create(
                new InetSocketAddress("127.0.0.1", 0), 0);

        server.createContext("/score", exchange -> {
            requestBody.set(new String(
                    exchange.getRequestBody().readAllBytes(),
                    StandardCharsets.UTF_8));

            byte[] response = """
                    {
                        "anomaly_score": 0.72,
                        "is_anomaly": true,
                        "escalate": true,
                        "reason": {"code": "TEST", "message": "Test"},
                        "threshold": {"field": "amount", "operator": ">", "value": 100}
                    }
                    """.getBytes(StandardCharsets.UTF_8);

            exchange.getResponseHeaders().set(
                    "Content-Type", "application/json");

            exchange.sendResponseHeaders(200, response.length);
            exchange.getResponseBody().write(response);
            exchange.close();
        });

        server.start();

        try {
            AnomalyScoringClient client = new AnomalyScoringClient(
                    "http://127.0.0.1:" + server.getAddress().getPort());

            Optional<BigDecimal> score = client.score(
                    new AnomalyFeatures(
                            "evt-test-001",
                            new BigDecimal("12.50"),
                            2,
                            new BigDecimal("1.25"),
                            1,
                            5,
                            "TRANSFER"
                    )
            );

            assertThat(score).contains(new BigDecimal("0.72"));

            assertThat(requestBody.get())
                    .contains("\"amount\":12.50")
                    .contains("\"velocity_10_steps\":2")
                    .contains("\"amount_zscore_10_steps\":1.25")
                    .contains("\"type\":\"TRANSFER\"")
                    .doesNotContain("destination_velocity_10_steps")
                    .doesNotContain("destination_transaction_count");

        } finally {
            server.stop(0);
        }
    }

    @Test
    void returnsEmptyWhenTheAnomalyServiceIsOffline() throws IOException {
        int unusedPort;

        try (java.net.ServerSocket socket =
                     new java.net.ServerSocket(0)) {
            unusedPort = socket.getLocalPort();
        }

        AnomalyScoringClient client = new AnomalyScoringClient(
                "http://127.0.0.1:" + unusedPort);

        Optional<BigDecimal> score = client.score(
                new AnomalyFeatures(
                        "evt-test-002",
                        new BigDecimal("12.50"),
                        1,
                        BigDecimal.ZERO,
                        0,
                        0,
                        "PAYMENT"
                )
        );

        assertThat(score).isEmpty();
    }

    private static final String GOOD_SCORE = "{\"anomaly_score\":0.2,\"is_anomaly\":false}";
    private static final String GOOD_PATTERNS = "{\"pattern_score\":0.0,\"is_suspicious\":false,\"patterns\":[],"
            + "\"detection_method\":\"DBSCAN\",\"model_version\":\"1.0\"}";

    @Test
    void usesTheScoreOnlyWhenEveryStepSucceeds() throws IOException {
        assertThat(scoreAndPersist(200, GOOD_SCORE, 200, GOOD_PATTERNS, 201).orElseThrow().anomalyScore())
                .isEqualByComparingTo("0.2");
    }

    /** An empty result makes CaseService use 1.0, so the case waits for a reviewer. */
    @Test
    void returnsEmptyForEveryFailedOrInvalidResponse() throws IOException {
        for (String score : new String[] {
                "", "null", "{}", "not json", "<html></html>", "{\"anomaly_score\":null}", "{\"anomaly_score\":-0.1}",
                "{\"anomaly_score\":1.1}", "{\"anomaly_score\":\"low\"}", "{\"anomaly_score\":NaN}"}) {
            assertThat(scoreAndPersist(200, score, 200, GOOD_PATTERNS, 201)).as("score " + score).isEmpty();
        }
        for (String patterns : new String[] {"", "{}", "not json", GOOD_PATTERNS.replace("0.0", "4.1")}) {
            assertThat(scoreAndPersist(200, GOOD_SCORE, 200, patterns, 201)).as("patterns " + patterns).isEmpty();
        }
        assertThat(scoreAndPersist(500, GOOD_SCORE, 200, GOOD_PATTERNS, 201)).isEmpty();
        assertThat(scoreAndPersist(200, GOOD_SCORE, 503, GOOD_PATTERNS, 201)).isEmpty();
        assertThat(scoreAndPersist(200, GOOD_SCORE, 200, GOOD_PATTERNS, 404)).isEmpty();
    }

    private static java.util.Optional<AnomalyScoringClient.AnomalyResult> scoreAndPersist(
            int scoreStatus, String score, int patternStatus, String patterns, int saveStatus) throws IOException {
        HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        respond(server, "/score", scoreStatus, score);
        respond(server, "/score/dbscan", patternStatus, patterns);
        respond(server, "/anomalies", saveStatus, "{\"anomaly_id\":1}");
        server.start();
        try {
            return new AnomalyScoringClient("http://127.0.0.1:" + server.getAddress().getPort())
                    .scoreAndPersist(new AnomalyFeatures(
                            "evt-1", new BigDecimal("12.50"), 2, new BigDecimal("1.25"), 1, 5, "TRANSFER"));
        } finally {
            server.stop(0);
        }
    }

    private static void respond(HttpServer server, String path, int status, String body) {
        server.createContext(path, exchange -> {
            exchange.getRequestBody().readAllBytes();
            byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().add("Content-Type", "application/json");
            exchange.sendResponseHeaders(status, bytes.length == 0 ? -1 : bytes.length);
            exchange.getResponseBody().write(bytes);
            exchange.close();
        });
    }
}
