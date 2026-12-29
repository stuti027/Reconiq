package com.reconiq.reporting.health;

import java.time.Instant;

import com.fasterxml.jackson.databind.JsonNode;

/** Contract 2.4: one row of the health list. */
public record ServiceHealth(
        int phase,
        String name,
        String status,
        String reason,
        Instant checkedAt,
        JsonNode details) {

    public static final String UP = "UP";
    public static final String DEGRADED = "DEGRADED";
    public static final String DOWN = "DOWN";
    public static final String UNKNOWN = "UNKNOWN";
    public static final String NOT_BUILT = "NOT_BUILT";

    public static final String NO_HEALTH_ENDPOINT = "NO_HEALTH_ENDPOINT";
    public static final String BAD_RESPONSE = "BAD_RESPONSE";
}
