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
import java.util.Optional;

@Component
public class AnomalyScoringClient {

    private static final Logger log = LoggerFactory.getLogger(AnomalyScoringClient.class);
    private static final BigDecimal MIN_SCORE = BigDecimal.ZERO;
    private static final BigDecimal MAX_SCORE = BigDecimal.ONE;

    private final RestClient restClient;

    public AnomalyScoringClient(
            @Value("${reconiq.anomaly-service.url:http://localhost:8001}") String serviceUrl) {
        SimpleClientHttpRequestFactory requestFactory = new SimpleClientHttpRequestFactory();
        requestFactory.setConnectTimeout(Duration.ofMillis(500));
        requestFactory.setReadTimeout(Duration.ofSeconds(1));
        this.restClient = RestClient.builder()
                .baseUrl(serviceUrl)
                .requestFactory(requestFactory)
                .build();
    }

    public Optional<BigDecimal> score(AnomalyFeatures features) {
        try {
            ScoreResponse response = restClient.post()
                    .uri("/score")
                    .body(features)
                    .retrieve()
                    .body(ScoreResponse.class);
            if (response == null
                    || response.anomalyScore() == null
                    || response.anomalyScore().compareTo(MIN_SCORE) < 0
                    || response.anomalyScore().compareTo(MAX_SCORE) > 0) {
                log.warn("Anomaly service returned an invalid score; case will fail closed");
                return Optional.empty();
            }
            return Optional.of(response.anomalyScore());
        } catch (RestClientException exception) {
            log.warn(
                    "Anomaly service request failed ({}); case will fail closed",
                    exception.getClass().getSimpleName());
            return Optional.empty();
        }
    }

    private record ScoreResponse(@JsonProperty("anomaly_score") BigDecimal anomalyScore) {
    }
}
