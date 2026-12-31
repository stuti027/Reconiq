package com.reconiq.reporting.health;

import java.time.Clock;
import java.time.Duration;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration
public class HealthConfig {

    @Bean
    HealthSettings healthSettings(
            @Value("${reporting.services.phase2-url}") String phase2Url,
            @Value("${reporting.services.phase4-url}") String phase4Url,
            @Value("${reporting.services.phase5-url}") String phase5Url,
            @Value("${reporting.services.phase6-url}") String phase6Url) {
        // Plan 7.1.2: 2 s timeout per service, answers kept for 10 s.
        return new HealthSettings(phase2Url, phase4Url, phase5Url, phase6Url,
                Duration.ofSeconds(2), Duration.ofSeconds(10));
    }

    @Bean
    Clock healthClock() {
        return Clock.systemUTC();
    }
}
