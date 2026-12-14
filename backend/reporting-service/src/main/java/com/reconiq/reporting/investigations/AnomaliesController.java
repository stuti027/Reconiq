package com.reconiq.reporting.investigations;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

import com.reconiq.reporting.common.Available;
import com.reconiq.reporting.common.UnavailableReason;

/** Contract 3.4. */
@RestController
public class AnomaliesController {

    private final InvestigationRepository investigations;

    public AnomaliesController(InvestigationRepository investigations) {
        this.investigations = investigations;
    }

    @GetMapping("/api/reporting/anomalies/summary")
    public AnomaliesSummary summary() {
        return new AnomaliesSummary(
                investigations.countFromAnomalies(),
                Available.unavailable(UnavailableReason.PHASE6_NOT_BUILT));
    }
}
