package com.reconiq.resolution.persistence.adapter;

import com.reconiq.resolution.port.CanonicalAmountPort;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.boot.autoconfigure.condition.ConditionalOnBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;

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
                SELECT event_id, transaction_id, amount_value, amount_currency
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

        // Group reported amounts by underlying transaction ID.
        Map<String, List<AmountRecord>> groupedAmounts = new TreeMap<>();

        for (Map<String, Object> row : rows) {

            String transactionId = (String) row.get("transaction_id");
            String currency = (String) row.get("amount_currency");
            BigDecimal amount = (BigDecimal) row.get("amount_value");

            if (transactionId == null
                    || currency == null
                    || amount == null) {
                return Optional.empty();
            }

            groupedAmounts.computeIfAbsent(
                    transactionId,
                    ignored -> new java.util.ArrayList<>()
            ).add(new AmountRecord(amount, currency));
        }

        BigDecimal totalDiscrepancy = BigDecimal.ZERO;

        for (List<AmountRecord> amounts : groupedAmounts.values()) {

            Set<String> currencies = new HashSet<>();

            for (AmountRecord record : amounts) {
                currencies.add(record.currency());
            }

            // Never compare or aggregate different currencies.
            if (currencies.size() != 1) {
                return Optional.empty();
            }

            BigDecimal minimum = amounts.get(0).amount();
            BigDecimal maximum = amounts.get(0).amount();

            for (AmountRecord record : amounts) {
                if (record.amount().compareTo(minimum) < 0) {
                    minimum = record.amount();
                }

                if (record.amount().compareTo(maximum) > 0) {
                    maximum = record.amount();
                }
            }

            totalDiscrepancy = totalDiscrepancy.add(
                    maximum.subtract(minimum)
            );
        }

        return Optional.of(totalDiscrepancy);
    }

    private record AmountRecord(
            BigDecimal amount,
            String currency) {
    }
}
