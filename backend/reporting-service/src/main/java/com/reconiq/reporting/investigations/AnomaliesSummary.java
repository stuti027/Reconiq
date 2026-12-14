package com.reconiq.reporting.investigations;

import com.reconiq.reporting.common.Available;

/** Contract 3.4. anomalies stays unavailable until Phase 6 exists. */
public record AnomaliesSummary(long casesFromAnomalies, Available<?> anomalies) {
}
