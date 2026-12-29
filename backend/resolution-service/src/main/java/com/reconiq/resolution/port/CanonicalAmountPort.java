package com.reconiq.resolution.port;

import java.math.BigDecimal;
import java.util.List;
import java.util.Optional;

public interface CanonicalAmountPort {

    /**
     * The difference between the sources' totals over the canonical rows the ids name.
     *
     * @param transactionIds Phase 3 sends canonical {@code transaction_id}s, which several rows can share.
     *                       Phase 6 sends {@code event_id}s, one per row. Both are accepted.
     * @return empty when the amount cannot be confirmed: an id is unknown or ambiguous, only one source has rows,
     *         or the currencies differ
     */
    Optional<BigDecimal> findDiscrepancyAmount(List<String> transactionIds);
}
