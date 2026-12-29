package com.reconiq.reconciliation.audit;

import java.time.Instant;

/**
 * Public audit row for GET /api/admin/audit.
 * Hash and signature stay on the stored record and are not returned here.
 */
public record AuditRecordResponse(
        Long id,
        Instant occurredAt,
        String eventType,
        String actor,
        String actorRoles,
        String action,
        String source,
        String details) {

    static AuditRecordResponse from(AuditRecord record) {
        return new AuditRecordResponse(
                record.getId(),
                record.getOccurredAt(),
                record.getEventType(),
                record.getActor(),
                record.getActorRoles(),
                record.getAction(),
                record.getSource(),
                record.getDetails());
    }
}
