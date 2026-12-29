package com.reconiq.reporting.transactions;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Optional;

import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Repository;

import com.reconiq.reporting.common.KeyCount;
import com.reconiq.reporting.common.Money;
import com.reconiq.reporting.common.PageParams;
import com.reconiq.reporting.common.SqlWhere;
import com.reconiq.reporting.transactions.TransactionDtos.CanonicalRow;
import com.reconiq.reporting.transactions.TransactionDtos.CurrencyTotal;
import com.reconiq.reporting.transactions.TransactionDtos.TransactionRow;

/** SQL for Page 2 on Phase 2's normalization.canonical_transactions (alias c). Callers check the table exists. */
@Repository
public class TransactionsRepository {

    private static final String FROM = " FROM normalization.canonical_transactions c";

    private final NamedParameterJdbcTemplate named;

    public TransactionsRepository(NamedParameterJdbcTemplate named) {
        this.named = named;
    }

    public List<KeyCount> countBy(String column, SqlWhere where) {
        // column is one of two fixed names chosen by the caller, never request input.
        if (!column.equals("c.source") && !column.equals("c.canonical_status")) {
            throw new IllegalArgumentException("not a groupable column: " + column);
        }
        return named.query("SELECT " + column + " AS k, count(*) AS n" + FROM + where.sql()
                        + " GROUP BY 1 ORDER BY n DESC, k",
                where.params(), (rs, i) -> new KeyCount(rs.getString("k"), rs.getLong("n")));
    }

    /** Sum per currency, only rows that have both an amount and a currency. Currencies are never added together. */
    public List<CurrencyTotal> amountByCurrency(SqlWhere where) {
        String condition = "c.amount_value IS NOT NULL AND c.amount_currency IS NOT NULL";
        return named.query("SELECT c.amount_currency AS currency, count(*) AS n, sum(c.amount_value) AS total" + FROM
                        + and(where, condition) + " GROUP BY 1 ORDER BY n DESC, currency",
                where.params(),
                (rs, i) -> CurrencyTotal.of(rs.getString("currency"), rs.getLong("n"), rs.getBigDecimal("total")));
    }

    /** Rows left out of amountByCurrency: no amount, or no currency. */
    public long countWithoutAmount(SqlWhere where) {
        Long n = named.queryForObject("SELECT count(*)" + FROM
                + and(where, "(c.amount_value IS NULL OR c.amount_currency IS NULL)"), where.params(), Long.class);
        return n == null ? 0 : n;
    }

    public List<KeyCount> topMerchants(SqlWhere where, int limit) {
        MapSqlParameterSource params = copy(where).addValue("limit", limit);
        return named.query("SELECT c.merchant_id AS k, count(*) AS n" + FROM + and(where, "c.merchant_id IS NOT NULL")
                        + " GROUP BY 1 ORDER BY n DESC, k LIMIT :limit",
                params, (rs, i) -> new KeyCount(rs.getString("k"), rs.getLong("n")));
    }

    public long count(SqlWhere where) {
        Long n = named.queryForObject("SELECT count(*)" + FROM + where.sql(), where.params(), Long.class);
        return n == null ? 0 : n;
    }

    public List<TransactionRow> page(SqlWhere where, TransactionSort sort, PageParams page) {
        MapSqlParameterSource params = copy(where).addValue("limit", page.size()).addValue("offset", page.offset());
        return named.query("""
                SELECT c.event_id, c.transaction_id, c.source, c.event_timestamp, c.transaction_type,
                       c.amount_value, c.amount_currency, c.status, c.canonical_status, c.merchant_id, c.settlement_id
                """ + FROM + where.sql() + sort.orderBy() + " LIMIT :limit OFFSET :offset",
                params,
                (rs, i) -> new TransactionRow(
                        rs.getString("event_id"),
                        rs.getString("transaction_id"),
                        rs.getString("source"),
                        instant(rs, "event_timestamp"),
                        rs.getString("transaction_type"),
                        Money.of(rs.getBigDecimal("amount_value"), rs.getString("amount_currency")),
                        rs.getString("status"),
                        rs.getString("canonical_status"),
                        rs.getString("merchant_id"),
                        rs.getString("settlement_id"),
                        null));
    }

    /** By event_id, the primary key. Never by transaction_id: 81 of the 197 sample events share one. */
    public Optional<CanonicalRow> findByEventId(String eventId) {
        return named.query("SELECT c.*" + FROM + " WHERE c.event_id = :eventId",
                new MapSqlParameterSource("eventId", eventId),
                (rs, i) -> new CanonicalRow(
                        rs.getString("event_id"),
                        rs.getString("transaction_id"),
                        rs.getString("source"),
                        instant(rs, "event_timestamp"),
                        rs.getString("reference_id"),
                        rs.getString("reference_key"),
                        rs.getString("transaction_type"),
                        Money.of(rs.getBigDecimal("amount_value"), rs.getString("amount_currency")),
                        rs.getString("status"),
                        rs.getString("canonical_status"),
                        rs.getString("merchant_id"),
                        rs.getString("customer_id"),
                        rs.getString("settlement_id"),
                        rs.getString("description"),
                        instant(rs, "processed_at")))
                .stream().findFirst();
    }

    /** Adds one more condition to an existing WHERE (or starts one). */
    private static String and(SqlWhere where, String condition) {
        return where.sql().isEmpty() ? " WHERE " + condition : where.sql() + " AND " + condition;
    }

    private static MapSqlParameterSource copy(SqlWhere where) {
        return new MapSqlParameterSource(where.params().getValues());
    }

    private static Instant instant(ResultSet rs, String column) throws SQLException {
        OffsetDateTime value = rs.getObject(column, OffsetDateTime.class);
        return value == null ? null : value.toInstant();
    }
}
