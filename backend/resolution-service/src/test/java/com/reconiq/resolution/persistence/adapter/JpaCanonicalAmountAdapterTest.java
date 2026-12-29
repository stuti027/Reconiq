package com.reconiq.resolution.persistence.adapter;

import com.reconiq.resolution.port.CanonicalAmountPort;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

@SpringBootTest(properties = {
        "spring.autoconfigure.exclude=",
        "spring.datasource.url=jdbc:postgresql://localhost:5432/reconiq_db",
        "spring.datasource.username=reconiq_user",
        "spring.datasource.password=reconiq_password",
        "spring.datasource.driver-class-name=org.postgresql.Driver",
        "spring.jpa.hibernate.ddl-auto=validate",
        "spring.jpa.open-in-view=false",
        "spring.flyway.enabled=true",
        "spring.flyway.locations=classpath:db/migration",
        "spring.flyway.schemas=resolution",
        "spring.flyway.default-schema=resolution"
})
@Transactional
class JpaCanonicalAmountAdapterTest {

    @Autowired
    private CanonicalAmountPort canonicalAmountPort;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Test
    void shouldCalculateDifferenceBetweenSourceTotals() {
        String gatewayEvent = insertCanonicalRow(
                "PAYMENT_GATEWAY", "5000.00", "INR");

        String bankEvent = insertCanonicalRow(
                "BANK", "4925.00", "INR");

        Optional<BigDecimal> result =
                canonicalAmountPort.findDiscrepancyAmount(
                        List.of(gatewayEvent, bankEvent));

        assertTrue(result.isPresent());
        assertEquals(
                0,
                new BigDecimal("75.00").compareTo(result.get())
        );
    }

    @Test
    void shouldAggregateMultipleRowsFromSameSource() {
        String gatewayEvent = insertCanonicalRow(
                "PAYMENT_GATEWAY", "10000.00", "INR");

        String bankEventOne = insertCanonicalRow(
                "BANK", "6000.00", "INR");

        String bankEventTwo = insertCanonicalRow(
                "BANK", "3925.00", "INR");

        Optional<BigDecimal> result =
                canonicalAmountPort.findDiscrepancyAmount(
                        List.of(gatewayEvent, bankEventOne, bankEventTwo));

        assertTrue(result.isPresent());
        assertEquals(
                0,
                new BigDecimal("75.00").compareTo(result.get())
        );
    }

    @Test
    void shouldReturnEmptyWhenAnEventIdDoesNotExist() {
        String gatewayEvent = insertCanonicalRow(
                "PAYMENT_GATEWAY", "5000.00", "INR");

        Optional<BigDecimal> result =
                canonicalAmountPort.findDiscrepancyAmount(
                        List.of(gatewayEvent, "UNKNOWN-" + UUID.randomUUID()));

        assertTrue(result.isEmpty());
    }

    @Test
    void shouldReturnEmptyForMixedCurrencies() {
        String gatewayEvent = insertCanonicalRow(
                "PAYMENT_GATEWAY", "5000.00", "INR");

        String bankEvent = insertCanonicalRow(
                "BANK", "4925.00", "USD");

        Optional<BigDecimal> result =
                canonicalAmountPort.findDiscrepancyAmount(
                        List.of(gatewayEvent, bankEvent));

        assertTrue(result.isEmpty());
    }

    @Test
    void shouldReturnEmptyWhenOnlyOneSourceExists() {
        String gatewayEvent = insertCanonicalRow(
                "PAYMENT_GATEWAY", "5000.00", "INR");

        Optional<BigDecimal> result =
                canonicalAmountPort.findDiscrepancyAmount(
                        List.of(gatewayEvent));

        assertTrue(result.isEmpty());
    }

    @Test
    void shouldReturnEmptyForEmptyEventIds() {
        assertTrue(
                canonicalAmountPort.findDiscrepancyAmount(List.of()).isEmpty()
        );
    }

    @Test
    void shouldIgnoreDuplicateEventIds() {
        String gatewayEvent = insertCanonicalRow(
                "PAYMENT_GATEWAY", "5000.00", "INR");

        String bankEvent = insertCanonicalRow(
                "BANK", "4925.00", "INR");

        Optional<BigDecimal> result =
                canonicalAmountPort.findDiscrepancyAmount(
                        List.of(gatewayEvent, gatewayEvent, bankEvent));

        assertTrue(result.isPresent());
        assertEquals(
                0,
                new BigDecimal("75.00").compareTo(result.get())
        );
    }

    @Test
    void shouldAcceptTheTransactionIdsPhaseThreeSends() {
        insertCanonicalRow("TXN-P3-GW", "PAYMENT_GATEWAY", "5000.00", "INR");
        insertCanonicalRow("TXN-P3-BANK", "BANK", "4925.00", "INR");

        assertAmount("75.00", List.of("TXN-P3-GW", "TXN-P3-BANK"));
    }

    @Test
    void shouldReadEveryRowThatSharesOneTransactionId() {
        insertCanonicalRow("TXN-P3-SHARED", "PAYMENT_GATEWAY", "5000.00", "INR");
        insertCanonicalRow("TXN-P3-SHARED", "BANK", "4925.00", "INR");

        assertAmount("75.00", List.of("TXN-P3-SHARED"));
    }

    @Test
    void shouldCountARowOnceWhenBothOfItsIdsAreSent() {
        String gatewayEvent = insertCanonicalRow(
                "TXN-P3-BOTH", "PAYMENT_GATEWAY", "5000.00", "INR");
        insertCanonicalRow("TXN-P3-BOTH", "BANK", "4925.00", "INR");

        assertAmount("75.00", List.of(gatewayEvent, "TXN-P3-BOTH"));
    }

    @Test
    void shouldReturnEmptyWhenOneTransactionIdIsUnknown() {
        insertCanonicalRow("TXN-P3-KNOWN", "PAYMENT_GATEWAY", "5000.00", "INR");
        insertCanonicalRow("TXN-P3-KNOWN", "BANK", "4925.00", "INR");

        assertTrue(canonicalAmountPort.findDiscrepancyAmount(
                List.of("TXN-P3-KNOWN", "TXN-P3-NOWHERE")).isEmpty());
    }

    @Test
    void shouldReturnEmptyWhenAnIdNamesTwoDifferentThings() {
        String event = insertCanonicalRow("PAYMENT_GATEWAY", "5000.00", "INR");
        // Two matching rows that use the first row's event ID as their transaction ID would hide its amount.
        insertCanonicalRow(event, "PAYMENT_GATEWAY", "1.00", "INR");
        insertCanonicalRow(event, "BANK", "1.00", "INR");

        assertTrue(canonicalAmountPort.findDiscrepancyAmount(
                List.of(event)).isEmpty());
    }

    private void assertAmount(String expected, List<String> ids) {
        BigDecimal amount = canonicalAmountPort.findDiscrepancyAmount(ids).orElseThrow();
        assertEquals(0, new BigDecimal(expected).compareTo(amount));
    }

    private String insertCanonicalRow(
            String source,
            String amount,
            String currency) {

        return insertCanonicalRow("TXN-" + UUID.randomUUID(), source, amount, currency);
    }

    private String insertCanonicalRow(
            String transactionId,
            String source,
            String amount,
            String currency) {

        String eventId = "CANONICAL-TEST-" + UUID.randomUUID();

        jdbcTemplate.update("""
                INSERT INTO normalization.canonical_transactions (
                    event_id,
                    transaction_id,
                    source,
                    event_timestamp,
                    amount_value,
                    amount_currency,
                    canonical_status
                )
                VALUES (?, ?, ?, CURRENT_TIMESTAMP, ?, ?, 'COMPLETED')
                """,
                eventId,
                transactionId,
                source,
                new BigDecimal(amount),
                currency
        );

        return eventId;
    }
}
