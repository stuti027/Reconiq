package com.reconiq.reporting.overview;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** Page 1 (Overview & Health): contract 2.2 and 2.3. Open to every role. */
@RestController
@RequestMapping("/api/reporting")
public class OverviewController {

    private final OverviewService service;

    public OverviewController(OverviewService service) {
        this.service = service;
    }

    @GetMapping("/overview")
    public OverviewResponse overview() {
        return service.overview();
    }

    @GetMapping("/funnel")
    public FunnelResponse funnel() {
        return service.funnel();
    }
}
