package com.reconiq.reconciliation.audit;

/** Invalid audit query parameter. Becomes HTTP 400. */
public class AuditQueryException extends RuntimeException {

    public AuditQueryException(String message) {
        super(message);
    }
}
