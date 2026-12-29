package com.reconiq.reporting.health;

import java.util.Map;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** Page 1: contract 2.4 and 2.5. /runtime-counters becomes Admin-only in part 8.8. */
@RestController
@RequestMapping("/api/reporting")
public class HealthController {

    private final HealthService service;

    public HealthController(HealthService service) {
        this.service = service;
    }

    /** Always 200: it reports on other services, so a service being down is data, not an error of this call. */
    @GetMapping("/health")
    public HealthResponse health() {
        return service.health();
    }

    @GetMapping("/runtime-counters")
    public Map<String, Object> runtimeCounters() {
        return service.runtimeCounters();
    }
}
