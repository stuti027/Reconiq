package com.reconiq.reporting.audit;

import java.util.Map;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import com.fasterxml.jackson.databind.JsonNode;

/**
 * Page 5 (Audit Trail): contract 2.10. A proxy to Person B's governance-service, so the dashboard keeps one API
 * origin (8095) and governance-service needs no CORS setup. Admin only.
 */
@RestController
@RequestMapping("/api/reporting/audit")
public class AuditController {

    private final AuditService service;

    public AuditController(AuditService service) {
        this.service = service;
    }

    @GetMapping
    public JsonNode records(@RequestParam Map<String, String> query) {
        return service.records(query);
    }

    @GetMapping("/summary")
    public Map<String, Object> summary() {
        return service.summary();
    }

    @PostMapping("/verify")
    public JsonNode verify() {
        return service.verify();
    }
}
