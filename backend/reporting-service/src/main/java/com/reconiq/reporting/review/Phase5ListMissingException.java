package com.reconiq.reporting.review;

/** Phase 5 has no workflow list endpoint, or that endpoint is not available. */
public class Phase5ListMissingException extends RuntimeException {

    public Phase5ListMissingException() {
        super("PHASE5_LIST_MISSING");
    }
}
