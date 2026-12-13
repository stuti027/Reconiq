package com.reconiq.reconciliation.audit;

import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** ADMIN audit verification. Authorization is enforced by SecurityConfig for /api/admin/**. */
@RestController
@RequestMapping("/api/admin")
public class AdminAuditVerifyController {

    private final AuditVerifyService auditVerifyService;

    public AdminAuditVerifyController(AuditVerifyService auditVerifyService) {
        this.auditVerifyService = auditVerifyService;
    }

    @PostMapping("/audit/verify")
    public AuditVerifyResponse verify() {
        return auditVerifyService.verifyAll();
    }
}
