package com.reconiq.reporting.common;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

/**
 * The tables other phases own and this service reads. Each phase creates its own table only when it first runs,
 * so an endpoint checks first and reports SOURCE_NOT_READY instead of failing with "relation does not exist".
 */
@Component
public class SourceTables {

    public static final String RAW_EVENTS = "ingestion.raw_transaction_events";
    public static final String CANONICAL = "normalization.canonical_transactions";
    public static final String CASES = "investigation.cases";
    public static final String PAST_CASES = "investigation.past_cases";

    private final JdbcTemplate jdbc;

    public SourceTables(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    /** to_regclass returns null for a table that doesn't exist (or that this role can't see). */
    public boolean exists(String qualifiedName) {
        Boolean exists = jdbc.queryForObject("SELECT to_regclass(?) IS NOT NULL", Boolean.class, qualifiedName);
        return Boolean.TRUE.equals(exists);
    }
}
