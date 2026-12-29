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
    public static final String MATCH_RESULTS = "reconciliation.match_results";
    public static final String ANOMALY_RESULTS = "anomaly_detection.anomaly_results";
    public static final String CASES = "investigation.cases";
    public static final String PAST_CASES = "investigation.past_cases";

    private final JdbcTemplate jdbc;

    public SourceTables(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    /**
     * True when the table exists and this role may read it. Asked through the catalog because to_regclass fails with
     * "permission denied" on a schema the role has no access to, which happens when a phase is added to a database
     * that was set up before reporting-readonly.sql covered its schema.
     */
    public boolean exists(String qualifiedName) {
        String[] name = qualifiedName.split("\\.", 2);
        Boolean readable = jdbc.queryForObject("""
                SELECT EXISTS (
                    SELECT 1 FROM pg_class t JOIN pg_namespace s ON s.oid = t.relnamespace
                    WHERE s.nspname = ? AND t.relname = ?
                      AND has_schema_privilege(s.oid, 'USAGE') AND has_table_privilege(t.oid, 'SELECT'))
                """, Boolean.class, name[0], name[1]);
        return Boolean.TRUE.equals(readable);
    }
}
