package com.reconiq.reconciliation.audit;

import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import com.reconiq.reconciliation.security.AuthenticatedActor;

@RestController
@RequestMapping("/api/audit")
public class AuditController {

    private final AuditService auditService;

    public AuditController(AuditService auditService) {
        this.auditService = auditService;
    }

    /**
     * The actor is the verified caller. An actor sent in the body is ignored, so nobody can record an event
     * under another name. SecurityConfig allows only reviewers here.
     */
    @PostMapping("/system-events")
    public ResponseEntity<AuditRecord> recordSystemEvent(
            @RequestBody SystemEventRequest request,
            Authentication authentication) {
        AuthenticatedActor actor = AuthenticatedActor.from(authentication);
        AuditRecord saved = auditService.recordSystemEvent(
                actor.name(),
                actor.roles(),
                request.action,
                request.source,
                request.details);
        return ResponseEntity.ok(saved);
    }

    public static class SystemEventRequest {
        public String action;
        public String source;
        public String details;
    }
}
