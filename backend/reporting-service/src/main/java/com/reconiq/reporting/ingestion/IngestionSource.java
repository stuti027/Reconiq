package com.reconiq.reporting.ingestion;

/**
 * The only way this service reads Phase 1 data. How Phase 1 data reaches the dashboard is still to be decided by
 * Phase 1's owner; if it changes (e.g. Phase 1 serves its own API), write a new implementation of this interface
 * and nothing else changes.
 */
public interface IngestionSource {

    /** False while Phase 1's storage doesn't exist yet. */
    boolean isAvailable();

    /** Number of raw events Phase 1 has stored. */
    long countEvents();
}
