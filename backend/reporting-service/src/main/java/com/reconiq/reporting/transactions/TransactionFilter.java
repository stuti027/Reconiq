package com.reconiq.reporting.transactions;

import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Set;

import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;

import com.reconiq.reporting.common.BadRequestException;
import com.reconiq.reporting.common.SqlWhere;
import com.reconiq.reporting.matching.MatchResultsRepository;

/**
 * Filters of Page 2 (contract 2.6 / 2.7), turned into a SQL WHERE clause on normalization.canonical_transactions
 * (alias {@code c}). Values are always bound parameters; only fixed column names appear in the SQL text.
 */
public record TransactionFilter(
        String source,
        String merchant,
        String status,
        String currency,
        Instant from,
        Instant to,
        String q,
        String match) {

    static final TransactionFilter NONE = new TransactionFilter(null, null, null, null, null, null, null, null);
    static final Set<String> STATUSES = Set.of("COMPLETED", "FAILED", "PENDING", "UNKNOWN");
    static final Set<String> MATCH_STATUSES = Set.of("MATCHED", "MATCHED_WITH_DIFFERENCE", "UNMATCHED", "DUPLICATE");
    static final int MAX_SEARCH_LENGTH = 100;

    /** Trims, upper-cases the enum-like filters, and rejects invalid values with 400. */
    public static TransactionFilter of(String source, String merchant, String status, String currency,
            Instant from, Instant to, String q, String match) {
        String s = upper(source);
        String st = upper(status);
        if (st != null && !STATUSES.contains(st)) {
            throw new BadRequestException("status must be one of COMPLETED, FAILED, PENDING, UNKNOWN");
        }
        String m = upper(match);
        if (m != null && !MATCH_STATUSES.contains(m)) {
            throw new BadRequestException("match must be one of MATCHED, MATCHED_WITH_DIFFERENCE, UNMATCHED, DUPLICATE");
        }
        if (from != null && to != null && !from.isBefore(to)) {
            throw new BadRequestException("from must be before to");
        }
        String search = blankToNull(q);
        if (search != null && search.length() > MAX_SEARCH_LENGTH) {
            throw new BadRequestException("q may be at most " + MAX_SEARCH_LENGTH + " characters");
        }
        return new TransactionFilter(s, blankToNull(merchant), st, upper(currency), from, to, search, m);
    }

    public SqlWhere where() {
        List<String> conditions = new ArrayList<>();
        MapSqlParameterSource params = new MapSqlParameterSource();
        if (source != null) {
            conditions.add("c.source = :source");
            params.addValue("source", source);
        }
        if (merchant != null) {
            conditions.add("c.merchant_id = :merchant");
            params.addValue("merchant", merchant);
        }
        if (status != null) {
            conditions.add("c.canonical_status = :status");
            params.addValue("status", status);
        }
        if (currency != null) {
            conditions.add("c.amount_currency = :currency");
            params.addValue("currency", currency);
        }
        if (from != null) {
            conditions.add("c.event_timestamp >= :from");
            params.addValue("from", from.atOffset(ZoneOffset.UTC));
        }
        if (to != null) {
            conditions.add("c.event_timestamp < :to");
            params.addValue("to", to.atOffset(ZoneOffset.UTC));
        }
        if (q != null) {
            // Contains-search on the two ids. % and _ typed by the user are matched literally.
            conditions.add("(c.event_id ILIKE :q ESCAPE '\\' OR c.transaction_id ILIKE :q ESCAPE '\\')");
            params.addValue("q", "%" + escapeLike(q) + "%");
        }
        if (match != null) {
            conditions.add("c.event_id IN (SELECT l.event_id FROM (" + MatchResultsRepository.LATEST
                    + ") l WHERE l.status = :match)");
            params.addValue("match", match);
        }
        String sql = conditions.isEmpty() ? "" : " WHERE " + String.join(" AND ", conditions);
        return new SqlWhere(sql, params);
    }

    static String escapeLike(String text) {
        return text.replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_");
    }

    private static String blankToNull(String value) {
        if (value == null) {
            return null;
        }
        String trimmed = value.trim();
        return trimmed.isEmpty() ? null : trimmed;
    }

    private static String upper(String value) {
        String v = blankToNull(value);
        return v == null ? null : v.toUpperCase(Locale.ROOT);
    }
}
