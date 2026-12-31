package com.reconiq.reporting.health;

import java.time.Duration;

/** Where the other services are, and how long to wait for / remember their answers. */
public record HealthSettings(
        String phase2Url,
        String phase4Url,
        String phase5Url,
        String phase6Url,
        Duration timeout,
        Duration cacheFor) {
}
