package com.reconiq.resolution.service;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.reconiq.resolution.api.dto.AnomalyFeatures;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;

import java.math.BigDecimal;
import java.time.Duration;
import java.util.List;
import java.util.Optional;

@Component
public class AnomalyScoringClient {

    private static final Logger log =
            LoggerFactory.getLogger(AnomalyScoringClient.class);

    private static final BigDecimal MIN_SCORE = BigDecimal.ZERO;
    private static final BigDecimal MAX_SCORE = BigDecimal.ONE;
    private static final BigDecimal MAX_PATTERN_SCORE =
            new BigDecimal("4.0");

    private final RestClient restClient;

    public AnomalyScoringClient(
            @Value("${reconiq.anomaly-service.url:http://localhost:8001}")
            String serviceUrl) {

        SimpleClientHttpRequestFactory requestFactory =
                new SimpleClientHttpRequestFactory();

        requestFactory.setConnectTimeout(Duration.ofMillis(500));
        requestFactory.setReadTimeout(Duration.ofSeconds(2));

        this.restClient = RestClient.builder()
                .baseUrl(serviceUrl)
                .requestFactory(requestFactory)
                .build();
    }

    public Optional<BigDecimal> score(AnomalyFeatures features) {
        try {
            ScoreResponse response = restClient.post()
                    .uri("/score")
                    .body(toScoreRequest(features))
                    .retrieve()
                    .body(ScoreResponse.class);

            if (response == null
                    || !isValidAnomalyScore(response.anomalyScore())) {
                log.warn("Isolation Forest returned an invalid score");
                return Optional.empty();
            }

            return Optional.of(response.anomalyScore());

        } catch (RestClientException exception) {
            log.warn(
                    "Isolation Forest request failed: {}",
                    exception.getClass().getSimpleName()
            );
            return Optional.empty();
        }
    }

    public Optional<AnomalyResult> scoreAndPersist(
            AnomalyFeatures features) {

        try {
            ScoreResponse isolationForest = restClient.post()
                    .uri("/score")
                    .body(toScoreRequest(features))
                    .retrieve()
                    .body(ScoreResponse.class);

            if (isolationForest == null
                    || !isValidAnomalyScore(
                            isolationForest.anomalyScore())) {
                log.warn("Invalid Isolation Forest response");
                return Optional.empty();
            }

            DBSCANResponse dbscan = restClient.post()
                    .uri("/score/dbscan")
                    .body(toDBSCANRequest(features))
                    .retrieve()
                    .body(DBSCANResponse.class);

            if (dbscan == null
                    || dbscan.patternScore() == null
                    || dbscan.patternScore().compareTo(
                            MIN_SCORE) < 0
                    || dbscan.patternScore().compareTo(
                            MAX_PATTERN_SCORE) > 0
                    || dbscan.detectionMethod() == null
                    || dbscan.modelVersion() == null) {

                log.warn("Invalid DBSCAN response");
                return Optional.empty();
            }

            boolean isAnomaly =
                    isolationForest.isAnomaly()
                    || dbscan.isSuspicious();

            String detectionMethod =
                    "ISOLATION_FOREST+" + dbscan.detectionMethod();

            AnomalyCreateRequest persistenceRequest =
                    new AnomalyCreateRequest(
                            features.eventId(),
                            isolationForest.anomalyScore(),
                            dbscan.patternScore(),
                            isAnomaly,
                            detectionMethod,
                            dbscan.patterns(),
                            dbscan.modelVersion()
                    );

            AnomalyResponse saved = restClient.post()
                    .uri("/anomalies")
                    .body(persistenceRequest)
                    .retrieve()
                    .body(AnomalyResponse.class);

            if (saved == null) {
                log.warn(
                        "Anomaly persistence returned an empty response"
                );
                return Optional.empty();
            }

            log.info(
                    "Persisted anomaly result for event {} with ID {}",
                    features.eventId(),
                    saved.anomalyId()
            );

            return Optional.of(new AnomalyResult(
                    isolationForest.anomalyScore(),
                    isAnomaly,
                    dbscan.patternScore(),
                    dbscan.patterns(),
                    detectionMethod,
                    dbscan.modelVersion()
            ));

        } catch (RestClientException exception) {
            log.warn(
                    "Anomaly analysis or persistence failed: {}",
                    exception.getClass().getSimpleName()
            );
            return Optional.empty();
        }
    }

    private ScoreRequest toScoreRequest(AnomalyFeatures features) {
        return new ScoreRequest(
                features.amount(),
                features.velocity10Steps(),
                features.amountZscore10Steps(),
                features.type()
        );
    }

    private DBSCANRequest toDBSCANRequest(
            AnomalyFeatures features) {

        return new DBSCANRequest(
                features.amount(),
                features.velocity10Steps(),
                features.amountZscore10Steps(),
                features.destinationVelocity10Steps(),
                features.destinationTransactionCount(),
                features.type()
        );
    }

    private boolean isValidAnomalyScore(BigDecimal score) {
        return score != null
                && score.compareTo(MIN_SCORE) >= 0
                && score.compareTo(MAX_SCORE) <= 0;
    }

    public record AnomalyResult(
            BigDecimal anomalyScore,
            boolean isAnomaly,
            BigDecimal patternScore,
            List<String> patterns,
            String detectionMethod,
            String modelVersion
    ) {
    }

    private record ScoreRequest(
            BigDecimal amount,

            @JsonProperty("velocity_10_steps")
            Integer velocity10Steps,

            @JsonProperty("amount_zscore_10_steps")
            BigDecimal amountZscore10Steps,

            String type
    ) {
    }

    private record DBSCANRequest(
            BigDecimal amount,

            @JsonProperty("velocity_10_steps")
            Integer velocity10Steps,

            @JsonProperty("amount_zscore_10_steps")
            BigDecimal amountZscore10Steps,

            @JsonProperty("destination_velocity_10_steps")
            Integer destinationVelocity10Steps,

            @JsonProperty("destination_transaction_count")
            Integer destinationTransactionCount,

            String type
    ) {
    }

    private record ScoreResponse(
            @JsonProperty("anomaly_score")
            BigDecimal anomalyScore,

            @JsonProperty("is_anomaly")
            boolean isAnomaly
    ) {
    }

    private record DBSCANResponse(
            @JsonProperty("pattern_score")
            BigDecimal patternScore,

            @JsonProperty("is_suspicious")
            boolean isSuspicious,

            List<String> patterns,

            @JsonProperty("detection_method")
            String detectionMethod,

            @JsonProperty("model_version")
            String modelVersion
    ) {
    }

    private record AnomalyCreateRequest(
            @JsonProperty("event_id")
            String eventId,

            @JsonProperty("anomaly_score")
            BigDecimal anomalyScore,

            @JsonProperty("pattern_score")
            BigDecimal patternScore,

            @JsonProperty("is_anomaly")
            boolean isAnomaly,

            @JsonProperty("detection_method")
            String detectionMethod,

            @JsonProperty("pattern_codes")
            List<String> patternCodes,

            @JsonProperty("model_version")
            String modelVersion
    ) {
    }

    private record AnomalyResponse(
            @JsonProperty("anomaly_id")
            Long anomalyId
    ) {
    }
}
