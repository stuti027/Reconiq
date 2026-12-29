package com.reconiq.reporting.anomalies;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import com.reconiq.reporting.anomalies.AnomalyDtos.AnomaliesSummary;
import com.reconiq.reporting.anomalies.AnomalyDtos.AnomalyDetail;
import com.reconiq.reporting.anomalies.AnomalyDtos.AnomalyRow;
import com.reconiq.reporting.common.PageParams;
import com.reconiq.reporting.common.PageResult;

/** Contract 3.4. Open to every role. */
@RestController
@RequestMapping("/api/reporting/anomalies")
public class AnomalyController {

    private final AnomalyService service;

    public AnomalyController(AnomalyService service) {
        this.service = service;
    }

    @GetMapping("/stats")
    public AnomaliesSummary stats() {
        return service.summary();
    }

    @GetMapping
    public PageResult<AnomalyRow> list(
            @RequestParam(required = false) Boolean flagged,
            @RequestParam(required = false) String pattern,
            @RequestParam(required = false) String q,
            @RequestParam(required = false) Integer page,
            @RequestParam(required = false) Integer size) {
        return service.list(AnomalyFilter.of(flagged, pattern, q), PageParams.of(page, size));
    }

    @GetMapping("/{eventId}")
    public AnomalyDetail detail(@PathVariable String eventId) {
        return service.detail(eventId);
    }
}
