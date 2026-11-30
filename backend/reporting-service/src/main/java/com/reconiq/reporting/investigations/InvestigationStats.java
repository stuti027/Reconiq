package com.reconiq.reporting.investigations;

import java.util.List;

import com.reconiq.reporting.common.Available;

/** Contract 3.1. endToEnd is Unavailable (NO_DATA_YET) when no case has finished. */
public record InvestigationStats(
        List<CountGroup> byStage,
        List<CountGroup> byResult,
        List<CountGroup> failuresByReason,
        Available<EndToEnd> endToEnd,
        long pastCasesStored) {
}
