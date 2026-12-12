package com.reconciliation.repository;

import com.reconciliation.model.CanonicalTransactionRecord;
import com.reconciliation.model.MatchingResult;
import com.reconciliation.model.MatchingState;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

@Repository
public class MatchResultRepository {

    private static final String INSERT_SQL = """
            INSERT INTO reconciliation.match_results
                (gateway_event_id, bank_event_id, match_strategy, status)
            VALUES (?, ?, ?, ?)
            ON CONFLICT DO NOTHING
            """;

    private final JdbcTemplate jdbcTemplate;

    public MatchResultRepository(JdbcTemplate jdbcTemplate) {
        this.jdbcTemplate = jdbcTemplate;
    }

    public void saveResults(
            List<MatchingResult> results,
            CanonicalTransactionRecord currentTransaction,
            MatchingState state) {

        Map<String, String> gatewayEventIds = eventIdsByTransactionId(
                state.getGatewayTransactions());
        Map<String, String> bankEventIds = eventIdsByTransactionId(
                state.getBankTransactions());
        addCurrentTransaction(currentTransaction, gatewayEventIds, bankEventIds);

        for (MatchingResult result : results) {
            if ("DUPLICATE".equals(result.getMatchingStrategy())) {
                saveDuplicateResult(
                        result,
                        currentTransaction,
                        state);
                continue;
            }

            List<String> gatewayIds = splitIds(result.getGatewayTransactionId());
            List<String> bankIds = splitIds(result.getBankTransactionId());

            if (gatewayIds.isEmpty() && bankIds.isEmpty()) {
                throw new IllegalStateException(
                        "Reconciliation result has no transaction identity");
            }

            for (String[] pair : expandPairs(gatewayIds, bankIds)) {
                String gatewayEventId = resolveEventId(
                        gatewayEventIds, pair[0], "gateway");
                String bankEventId = resolveEventId(
                        bankEventIds, pair[1], "bank");

                jdbcTemplate.update(
                        INSERT_SQL,
                        gatewayEventId,
                        bankEventId,
                        result.getMatchingStrategy(),
                        result.getStatus()
                );
            }
        }
    }

    private void saveDuplicateResult(
            MatchingResult result,
            CanonicalTransactionRecord currentTransaction,
            MatchingState state) {

        if (currentTransaction == null
                || currentTransaction.getEventId() == null
                || currentTransaction.getTransactionId() == null) {
            throw new IllegalStateException(
                    "Cannot persist a duplicate without the current event");
        }

        boolean isGateway = "PAYMENT_GATEWAY".equals(
                currentTransaction.getSource());
        boolean isBank = "BANK".equals(currentTransaction.getSource());
        if (!isGateway && !isBank) {
            throw new IllegalStateException(
                    "Cannot persist a duplicate from source "
                            + currentTransaction.getSource());
        }

        String currentTransactionId = result.getGatewayTransactionId();
        if (!Objects.equals(
                currentTransaction.getTransactionId(), currentTransactionId)) {
            throw new IllegalStateException(
                    "Duplicate result does not identify the current transaction");
        }
        if (result.getBankTransactionId() == null) {
            throw new IllegalStateException(
                    "Duplicate result has no existing transaction identity");
        }

        List<CanonicalTransactionRecord> sameSourceTransactions = isGateway
                ? state.getGatewayTransactions()
                : state.getBankTransactions();
        String duplicateEventId = sameSourceTransactions.stream()
                .filter(transaction -> Objects.equals(
                        result.getBankTransactionId(), transaction.getTransactionId()))
                .map(CanonicalTransactionRecord::getEventId)
                .filter(eventId -> !eventId.equals(currentTransaction.getEventId()))
                .findFirst()
                .orElseThrow(() -> new IllegalStateException(
                        "Cannot resolve the existing event for duplicate transaction "
                                + result.getBankTransactionId()));

        saveSingleSideResult(
                isGateway ? currentTransaction.getEventId() : null,
                isBank ? currentTransaction.getEventId() : null,
                result);
        saveSingleSideResult(
                isGateway ? duplicateEventId : null,
                isBank ? duplicateEventId : null,
                result);
    }

    private void saveSingleSideResult(
            String gatewayEventId,
            String bankEventId,
            MatchingResult result) {

        jdbcTemplate.update(
                INSERT_SQL,
                gatewayEventId,
                bankEventId,
                result.getMatchingStrategy(),
                result.getStatus()
        );
    }

    private static Map<String, String> eventIdsByTransactionId(
            List<CanonicalTransactionRecord> transactions) {

        Map<String, String> eventIds = new HashMap<>();
        for (CanonicalTransactionRecord transaction : transactions) {
            if (transaction.getTransactionId() != null
                    && transaction.getEventId() != null) {
                eventIds.putIfAbsent(
                        transaction.getTransactionId(),
                        transaction.getEventId());
            }
        }
        return eventIds;
    }

    private static void addCurrentTransaction(
            CanonicalTransactionRecord transaction,
            Map<String, String> gatewayEventIds,
            Map<String, String> bankEventIds) {

        if (transaction == null || transaction.getTransactionId() == null) {
            return;
        }
        if ("PAYMENT_GATEWAY".equals(transaction.getSource())) {
            gatewayEventIds.put(
                    transaction.getTransactionId(), transaction.getEventId());
        } else if ("BANK".equals(transaction.getSource())) {
            bankEventIds.put(
                    transaction.getTransactionId(), transaction.getEventId());
        }
    }

    private static List<String> splitIds(String transactionIds) {
        if (transactionIds == null || transactionIds.isBlank()) {
            return List.of();
        }
        return List.of(transactionIds.split(",")).stream()
                .map(String::trim)
                .filter(id -> !id.isEmpty())
                .toList();
    }

    private static List<String[]> expandPairs(
            List<String> gatewayIds,
            List<String> bankIds) {

        List<String[]> pairs = new ArrayList<>();
        if (gatewayIds.isEmpty()) {
            for (String bankId : bankIds) {
                pairs.add(new String[]{null, bankId});
            }
        } else if (bankIds.isEmpty()) {
            for (String gatewayId : gatewayIds) {
                pairs.add(new String[]{gatewayId, null});
            }
        } else if (gatewayIds.size() == 1) {
            for (String bankId : bankIds) {
                pairs.add(new String[]{gatewayIds.get(0), bankId});
            }
        } else if (bankIds.size() == 1) {
            for (String gatewayId : gatewayIds) {
                pairs.add(new String[]{gatewayId, bankIds.get(0)});
            }
        } else {
            for (String gatewayId : gatewayIds) {
                for (String bankId : bankIds) {
                    pairs.add(new String[]{gatewayId, bankId});
                }
            }
        }
        return pairs;
    }

    private static String resolveEventId(
            Map<String, String> eventIds,
            String transactionId,
            String side) {

        if (transactionId == null) {
            return null;
        }
        String eventId = eventIds.get(transactionId);
        if (eventId == null) {
            throw new IllegalStateException(
                    "Cannot resolve " + side + " event id for transaction "
                            + transactionId);
        }
        return eventId;
    }
}
