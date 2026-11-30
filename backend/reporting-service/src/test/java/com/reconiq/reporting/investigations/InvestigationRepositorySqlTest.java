package com.reconiq.reporting.investigations;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.Set;

import org.junit.jupiter.api.Test;

/**
 * The live intake table has no result or finished_at column until the Phase 4 worker migrates it.
 * Selecting those columns is what turned an empty cases table into HTTP 500.
 */
class InvestigationRepositorySqlTest {

    private static final Set<String> INTAKE_COLUMNS = Set.of(
            "case_id", "source_phase", "transaction_ids", "context", "content_hash", "status", "received_at");

    private static final Set<String> LIFECYCLE_COLUMNS = Set.of(
            "case_id", "source_phase", "transaction_ids", "status", "received_at",
            "result", "failure_reason", "finished_at", "delivered_at", "delivery_attempts", "last_error");

    @Test
    void emptyIntakeTableDoesNotSelectColumnsThatAreNotThere() {
        String list = InvestigationRepository.listSql(INTAKE_COLUMNS);
        String detail = InvestigationRepository.detailSql(INTAKE_COLUMNS);

        assertThat(list).doesNotContain("result->>");
        assertThat(list).doesNotContain("result::");
        assertThat(list).contains("NULL::text AS result_status");
        assertThat(list).contains("NULL::int AS attempts");
        assertThat(list).contains("NULL::timestamptz AS finished_at");
        assertThat(list).contains("NULL::timestamptz AS delivered_at");
        assertThat(list).doesNotContain(", finished_at,");

        assertThat(detail).doesNotContain("result::text");
        assertThat(detail).contains("NULL::text AS result");
        assertThat(detail).contains("0 AS delivery_attempts");
        assertThat(detail).contains("NULL::text AS last_error");
        assertThat(detail).doesNotContain("failure_reason");
    }

    @Test
    void lifecycleColumnsAreReadOnceTheWorkerHasAddedThem() {
        String list = InvestigationRepository.listSql(LIFECYCLE_COLUMNS);
        String detail = InvestigationRepository.detailSql(LIFECYCLE_COLUMNS);

        assertThat(list).contains("result->>'status' AS result_status");
        assertThat(list).contains("(result->>'attempts')::int");
        assertThat(list).contains("received_at, finished_at AS finished_at");
        assertThat(list).contains("delivered_at AS delivered_at");

        assertThat(detail).contains("result::text AS result");
        assertThat(detail).contains("finished_at AS finished_at");
        assertThat(detail).contains("delivery_attempts AS delivery_attempts");
        assertThat(detail).contains("last_error AS last_error");
    }
}
