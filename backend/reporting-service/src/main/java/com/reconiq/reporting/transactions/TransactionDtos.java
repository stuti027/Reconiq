package com.reconiq.reporting.transactions;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;

import com.fasterxml.jackson.databind.JsonNode;
import com.reconiq.reporting.common.Available;
import com.reconiq.reporting.common.KeyCount;
import com.reconiq.reporting.common.Money;
import com.reconiq.reporting.matching.MatchDtos.MatchResult;

/** Response shapes of contract 2.6-2.8. */
public final class TransactionDtos {

    private TransactionDtos() {
    }

    /** 2.7: one row of the transactions table. matchStatus is null while Phase 3 has no result for the event. */
    public record TransactionRow(
            String eventId,
            String transactionId,
            String source,
            Instant eventTimestamp,
            String transactionType,
            Money amount,
            String status,
            String canonicalStatus,
            String merchantId,
            String settlementId,
            String matchStatus) {

        TransactionRow withMatchStatus(String latest) {
            return new TransactionRow(eventId, transactionId, source, eventTimestamp, transactionType, amount,
                    status, canonicalStatus, merchantId, settlementId, latest);
        }
    }

    /** 2.8: the canonical row (all columns of Phase 2's table). */
    public record CanonicalRow(
            String eventId,
            String transactionId,
            String source,
            Instant eventTimestamp,
            String referenceId,
            String referenceKey,
            String transactionType,
            Money amount,
            String status,
            String canonicalStatus,
            String merchantId,
            String customerId,
            String settlementId,
            String description,
            Instant processedAt) {
    }

    /** 2.8: what Phase 1 stored for the event. */
    public record RawEvent(String eventType, Instant ingestedAt, JsonNode rawPayload) {
    }

    /** 2.8. */
    public record TransactionDetail(
            CanonicalRow canonical,
            Available<RawEvent> raw,
            Available<List<MatchResult>> matchResults) {
    }

    /** 2.6: total of one currency. */
    public record CurrencyTotal(String currency, long count, Money total) {
        static CurrencyTotal of(String currency, long count, BigDecimal sum) {
            return new CurrencyTotal(currency, count, Money.of(sum, currency));
        }
    }

    /** 2.6: processed_at - ingested_at, in seconds (up to 3 decimals). */
    public record Latency(double medianSeconds, double maxSeconds) {
    }

    /** 2.6. */
    public record TransactionStats(
            List<KeyCount> bySource,
            List<KeyCount> byCanonicalStatus,
            List<CurrencyTotal> amountByCurrency,
            long withoutAmount,
            List<KeyCount> topMerchants,
            Available<Latency> normalizationLatency) {
    }
}
