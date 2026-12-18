package com.reconiq.resolution.persistence.adapter;

import com.reconiq.resolution.port.CanonicalAmountPort;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.TreeMap;

@Repository
@ConditionalOnProperty(name = "spring.datasource.url")
public class JpaCanonicalAmountAdapter implements CanonicalAmountPort {

    private final JdbcTemplate jdbcTemplate;

    public JpaCanonicalAmountAdapter(JdbcTemplate jdbcTemplate) {
        this.jdbcTemplate = jdbcTemplate;
    }

    @Override
    @Transactional(readOnly = true)
    public Optional<BigDecimal> findDiscrepancyAmount(
            List<String> transactionIds) {

        if (transactionIds == null || transactionIds.isEmpty()) {
            return Optional.empty();
        }

        List<String> eventIds = transactionIds.stream()
                .distinct()
                .toList();

        String placeholders = String.join(
                ",",
                java.util.Collections.nCopies(eventIds.size(), "?")
        );

        String sql = """
                SELECT event_id, source, amount_value, amount_currency
                FROM normalization.canonical_transactions
                WHERE event_id IN (%s)
                """.formatted(placeholders);

        List<Map<String, Object>> rows = jdbcTemplate.queryForList(
                sql,
                eventIds.toArray()
        );

        // Every supplied canonical event ID must exist.
        if (rows.size() != eventIds.size()) {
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
}
