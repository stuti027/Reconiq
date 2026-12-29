
package com.reconciliation.repository;

import com.reconciliation.model.CanonicalTransactionRecord;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import java.sql.Timestamp;
import java.time.Duration;
import java.time.Instant;
import java.util.List;

@Repository
public class PendingReconciliationRepository {

    private static final String REGISTER_SQL = """
            INSERT INTO reconciliation.pending_reconciliations (
                event_id,
                transaction_id,
                settlement_id,
                source,
                first_seen_at,
                finalize_after
            )
            VALUES (?, ?, ?, ?, now(), ?)
            ON CONFLICT (event_id)
            DO UPDATE SET
                transaction_id = EXCLUDED.transaction_id,
                settlement_id = EXCLUDED.settlement_id,
                source = EXCLUDED.source,
                updated_at = now()
            WHERE reconciliation.pending_reconciliations.finalized_at IS NULL
            """;

    private static final String FIND_DUE_SQL = """
            SELECT
                event_id,
                transaction_id,
                settlement_id,
                source,
                first_seen_at,
                finalize_after
            FROM reconciliation.pending_reconciliations
            WHERE finalized_at IS NULL
              AND finalize_after <= now()
            ORDER BY finalize_after ASC
            """;

    private static final String MARK_FINALIZED_SQL = """
            UPDATE reconciliation.pending_reconciliations
            SET
                finalized_at = now(),
                case_created = ?,
                updated_at = now()
            WHERE event_id = ?
              AND finalized_at IS NULL
            """;

    private final JdbcTemplate jdbcTemplate;

    public PendingReconciliationRepository(
            JdbcTemplate jdbcTemplate) {
        this.jdbcTemplate = jdbcTemplate;
    }

    public void register(
            CanonicalTransactionRecord transaction,
            Duration waitingPeriod) {

        if (transaction == null
                || transaction.getEventId() == null
                || transaction.getTransactionId() == null
                || transaction.getSource() == null) {
            return;
        }

        Duration effectiveWaitingPeriod =
                waitingPeriod == null || waitingPeriod.isNegative()
                        ? Duration.ZERO
                        : waitingPeriod;

        Instant finalizeAfter =
                Instant.now().plus(effectiveWaitingPeriod);

        jdbcTemplate.update(
                REGISTER_SQL,
                transaction.getEventId(),
                transaction.getTransactionId(),
                transaction.getSettlementId(),
                transaction.getSource(),
                Timestamp.from(finalizeAfter)
        );
    }

    public List<PendingReconciliation> findDue() {

        return jdbcTemplate.query(
                FIND_DUE_SQL,
                (rs, rowNum) -> new PendingReconciliation(
                        rs.getString("event_id"),
                        rs.getString("transaction_id"),
                        rs.getString("settlement_id"),
                        rs.getString("source"),
                        rs.getTimestamp("first_seen_at").toInstant(),
                        rs.getTimestamp("finalize_after").toInstant()
                )
        );
    }

    public void markFinalized(
            String eventId,
            boolean caseCreated) {

        if (eventId == null || eventId.isBlank()) {
            return;
        }

        jdbcTemplate.update(
                MARK_FINALIZED_SQL,
                caseCreated,
                eventId
        );
    }

    public record PendingReconciliation(
            String eventId,
            String transactionId,
            String settlementId,
            String source,
            Instant firstSeenAt,
            Instant finalizeAfter
    ) {
    }
}
