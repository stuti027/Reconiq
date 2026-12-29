
package com.reconciliation.repository;

import com.reconciliation.model.CanonicalTransactionRecord;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import java.sql.Timestamp;
import java.time.Duration;
import java.time.Instant;
import java.util.Collection;
import java.util.List;

@Repository
public class PendingReconciliationRepository {

    private static final int ADVISORY_LOCK_NAMESPACE = 73129;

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
            ORDER BY finalize_after ASC, event_id ASC
            """;

    private static final String TRY_CLAIM_GROUP_SQL = """
            SELECT pg_try_advisory_xact_lock(?, hashtext(?))
            """;

    private static final String SETTLEMENT_GROUP_DUE_SQL = """
            SELECT NOT EXISTS (
                SELECT 1
                FROM reconciliation.pending_reconciliations
                WHERE settlement_id = ?
                  AND finalized_at IS NULL
                  AND finalize_after > now()
            )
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
                || transaction.getEventId().isBlank()
                || transaction.getTransactionId() == null
                || transaction.getTransactionId().isBlank()
                || transaction.getSource() == null
                || transaction.getSource().isBlank()) {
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

    /**
     * Claims a logical settlement or event group for the duration
     * of the surrounding database transaction.
     *
     * The caller must execute this method inside a transaction.
     */
    public boolean tryClaimGroup(String groupKey) {

        if (groupKey == null || groupKey.isBlank()) {
            return false;
        }

        Boolean claimed = jdbcTemplate.queryForObject(
                TRY_CLAIM_GROUP_SQL,
                Boolean.class,
                ADVISORY_LOCK_NAMESPACE,
                groupKey
        );

        return Boolean.TRUE.equals(claimed);
    }

    /**
     * A settlement group is due only when every active pending member
     * of that settlement has completed its own waiting period.
     */
    public boolean isSettlementGroupDue(String settlementId) {

        if (settlementId == null || settlementId.isBlank()) {
            return false;
        }

        Boolean due = jdbcTemplate.queryForObject(
                SETTLEMENT_GROUP_DUE_SQL,
                Boolean.class,
                settlementId
        );

        return Boolean.TRUE.equals(due);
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

    public void markFinalizedForEvents(
            Collection<String> eventIds,
            boolean caseCreated) {

        if (eventIds == null || eventIds.isEmpty()) {
            return;
        }

        for (String eventId : eventIds) {
            markFinalized(eventId, caseCreated);
        }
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
