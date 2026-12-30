package com.reconiq.resolution.persistence.adapter;

import com.reconiq.resolution.port.CanonicalAmountPort;
import com.reconiq.resolution.port.CanonicalStatusPort;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.util.Collection;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.TreeMap;
import java.util.stream.Stream;

@Repository
@ConditionalOnProperty(name = "spring.datasource.url")
public class JpaCanonicalAmountAdapter implements CanonicalAmountPort, CanonicalStatusPort {

    private static final Set<String> FINAL_STATUSES = Set.of("COMPLETED", "FAILED");

    private final JdbcTemplate jdbcTemplate;

    public JpaCanonicalAmountAdapter(JdbcTemplate jdbcTemplate) {
        this.jdbcTemplate = jdbcTemplate;
    }

    @Override
    @Transactional(readOnly = true)
    public Optional<BigDecimal> findDiscrepancyAmount(
            List<String> transactionIds) {

        Collection<Map<String, Object>> rows = findRows(transactionIds);

        if (rows.isEmpty()) {
            return Optional.empty();
        }

        // Aggregate amounts separately for each source.
        Map<String, BigDecimal> sourceTotals = new TreeMap<>();
        Set<String> currencies = new HashSet<>();

        for (Map<String, Object> row : rows) {

            String source = (String) row.get("source");
            String currency = (String) row.get("amount_currency");
            BigDecimal amount = (BigDecimal) row.get("amount_value");

            if (source == null
                    || currency == null
                    || amount == null) {
                return Optional.empty();
            }

            sourceTotals.merge(source, amount, BigDecimal::add);
            currencies.add(currency);
        }

        // Amounts from different currencies cannot be compared.
        if (currencies.size() != 1 || sourceTotals.size() < 2) {
            return Optional.empty();
        }

        BigDecimal minimum = null;
        BigDecimal maximum = null;

        for (BigDecimal total : sourceTotals.values()) {

            if (minimum == null || total.compareTo(minimum) < 0) {
                minimum = total;
            }

            if (maximum == null || total.compareTo(maximum) > 0) {
                maximum = total;
            }
        }

        if (minimum == null || maximum == null) {
            return Optional.empty();
        }

        return Optional.of(maximum.subtract(minimum));
    }

    @Override
    @Transactional(readOnly = true)
    public boolean haveSameFinalStatus(List<String> transactionIds) {

        Set<Object> statuses = new HashSet<>();

        for (Map<String, Object> row : findRows(transactionIds)) {
            statuses.add(row.get("canonical_status"));
        }

        return statuses.size() == 1 && FINAL_STATUSES.containsAll(statuses);
    }

    /** One row per event. Empty when an ID is unknown or ambiguous. */
    private Collection<Map<String, Object>> findRows(List<String> transactionIds) {

        if (transactionIds == null || transactionIds.isEmpty()) {
            return List.of();
        }

        List<String> ids = transactionIds.stream()
                .distinct()
                .toList();

        String placeholders = String.join(
                ",",
                java.util.Collections.nCopies(ids.size(), "?")
        );

        String sql = """
                SELECT event_id, transaction_id, source, amount_value, amount_currency, canonical_status
                FROM normalization.canonical_transactions
                WHERE transaction_id IN (%s) OR event_id IN (%s)
                """.formatted(placeholders, placeholders);

        List<Map<String, Object>> found = jdbcTemplate.queryForList(
                sql,
                Stream.concat(ids.stream(), ids.stream()).toArray()
        );

        // Keyed by event ID, so a row that two of the IDs name counts once.
        Map<String, Map<String, Object>> rows = new LinkedHashMap<>();

        for (String id : ids) {
            List<Map<String, Object>> named = rowsNamedBy(id, found);

            if (named.isEmpty()) {
                return List.of();
            }

            named.forEach(row -> rows.put((String) row.get("event_id"), row));
        }

        return rows.values();
    }

    /** Empty when the ID is unknown, or is the transaction ID of some rows and the event ID of a different one. */
    private static List<Map<String, Object>> rowsNamedBy(
            String id,
            List<Map<String, Object>> found) {

        List<Map<String, Object>> byTransactionId = found.stream()
                .filter(row -> id.equals(row.get("transaction_id")))
                .toList();

        List<Map<String, Object>> byEventId = found.stream()
                .filter(row -> id.equals(row.get("event_id")))
                .toList();

        if (byTransactionId.isEmpty()) {
            return byEventId;
        }

        return byTransactionId.containsAll(byEventId)
                ? byTransactionId
                : List.of();
    }
}
