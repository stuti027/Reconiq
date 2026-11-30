package com.reconiq.reporting.health;

import java.util.List;

/** Contract 2.4: GET /api/reporting/health. */
public record HealthResponse(List<ServiceHealth> services, long cacheSeconds) {
}
