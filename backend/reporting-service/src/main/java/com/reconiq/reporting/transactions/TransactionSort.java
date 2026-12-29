package com.reconiq.reporting.transactions;

import java.util.Locale;
import java.util.Map;

import com.reconiq.reporting.common.BadRequestException;

/**
 * Contract 2.7 sort: "column,asc|desc" from an allow-list. The SQL text comes only from this fixed map, never from
 * the request, so the sort parameter can't inject SQL.
 */
public record TransactionSort(String column, boolean ascending) {

    private static final Map<String, String> COLUMNS = Map.of(
            "eventTimestamp", "c.event_timestamp",
            "amount", "c.amount_value",
            "merchantId", "c.merchant_id",
            "source", "c.source",
            "canonicalStatus", "c.canonical_status");

    public static final TransactionSort DEFAULT = new TransactionSort("eventTimestamp", false);

    public static TransactionSort parse(String sort) {
        if (sort == null || sort.isBlank()) {
            return DEFAULT;
        }
        String[] parts = sort.split(",", -1);
        String column = parts[0].trim();
        if (!COLUMNS.containsKey(column) || parts.length > 2) {
            throw new BadRequestException("Unknown sort column: " + column
                    + " (allowed: eventTimestamp, amount, merchantId, source, canonicalStatus)");
        }
        boolean ascending = false;
        if (parts.length == 2) {
            String direction = parts[1].trim().toLowerCase(Locale.ROOT);
            if (!direction.equals("asc") && !direction.equals("desc")) {
                throw new BadRequestException("Sort direction must be asc or desc");
            }
            ascending = direction.equals("asc");
        }
        return new TransactionSort(column, ascending);
    }

    /**
     * ORDER BY clause. Missing values last either way; event_id breaks ties so paging is stable.
     * Amounts in different currencies can't be compared, so sorting by amount groups by currency first
     * (alphabetical) and orders by amount within each currency.
     */
    public String orderBy() {
        String direction = ascending ? " ASC" : " DESC";
        String prefix = column.equals("amount") ? "c.amount_currency ASC NULLS LAST, " : "";
        return " ORDER BY " + prefix + COLUMNS.get(column) + direction + " NULLS LAST, c.event_id ASC";
    }
}
