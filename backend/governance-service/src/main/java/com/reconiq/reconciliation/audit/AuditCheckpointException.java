package com.reconiq.reconciliation.audit;

import com.reconiq.reconciliation.audit.AuditVerifyResponse.Problem;

/** The checkpoint is missing, damaged, or does not match the database, so the trail cannot be trusted or extended. */
public class AuditCheckpointException extends IllegalStateException {

    private final transient Problem problem;

    AuditCheckpointException(Problem problem, String message, Throwable cause) {
        super(message, cause);
        this.problem = problem;
    }

    AuditCheckpointException(Problem problem, String message) {
        this(problem, message, null);
    }

    Problem problem() {
        return problem;
    }
}
