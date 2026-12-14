package com.reconiq.reporting.config;

import java.time.Duration;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.web.client.RestClient;

/** Shared HTTP client for Phase 5 workflow calls and optional Phase 8 audit writes. */
@Configuration
public class ReportingHttpConfig {

    @Bean
    RestClient reportingRestClient(
            RestClient.Builder builder,
            @Value("${reporting.phase5.connect-timeout-ms:2000}") int connectTimeoutMs,
            @Value("${reporting.phase5.read-timeout-ms:5000}") int readTimeoutMs) {
        SimpleClientHttpRequestFactory factory = new SimpleClientHttpRequestFactory();
        factory.setConnectTimeout(Duration.ofMillis(connectTimeoutMs));
        factory.setReadTimeout(Duration.ofMillis(readTimeoutMs));
        return builder.requestFactory(factory).build();
    }
}
