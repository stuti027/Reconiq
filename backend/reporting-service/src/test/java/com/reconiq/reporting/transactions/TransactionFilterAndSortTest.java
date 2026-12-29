package com.reconiq.reporting.transactions;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Instant;

import org.junit.jupiter.api.Test;

import com.reconiq.reporting.common.BadRequestException;
import com.reconiq.reporting.common.SqlWhere;

class TransactionFilterAndSortTest {

    @Test
    void noFilterMeansNoWhereClause() {
        SqlWhere where = TransactionFilter.of(null, " ", "", null, null, null, null, null).where();
        assertThat(where.sql()).isEmpty();
        assertThat(where.params().getParameterNames()).isEmpty();
    }

    @Test
    void valuesAreBoundNeverPastedIntoTheSql() {
        String hostile = "x' OR '1'='1";
        SqlWhere where = TransactionFilter.of(hostile, hostile, null, null, null, null, hostile, null).where();
        assertThat(where.sql()).doesNotContain("OR '1'");
        assertThat(where.sql()).contains("c.source = :source", "c.merchant_id = :merchant", "ILIKE :q");
        assertThat(where.params().getValue("merchant")).isEqualTo(hostile);
    }

    @Test
    void enumLikeFiltersAreTrimmedAndUpperCased() {
        TransactionFilter f = TransactionFilter.of(" bank ", "MER003", "completed", "inr", null, null, null, null);
        assertThat(f.source()).isEqualTo("BANK");
        assertThat(f.status()).isEqualTo("COMPLETED");
        assertThat(f.currency()).isEqualTo("INR");
        assertThat(f.merchant()).isEqualTo("MER003");
    }

    @Test
    void invalidFiltersAre400() {
        assertThatThrownBy(() -> TransactionFilter.of(null, null, "DONE", null, null, null, null, null))
                .isInstanceOf(BadRequestException.class);
        assertThatThrownBy(() -> TransactionFilter.of(null, null, null, null, null, null, null, "ALMOST"))
                .isInstanceOf(BadRequestException.class);
        Instant t = Instant.parse("2026-08-20T00:00:00Z");
        assertThatThrownBy(() -> TransactionFilter.of(null, null, null, null, t, t, null, null))
                .isInstanceOf(BadRequestException.class);
        assertThatThrownBy(() -> TransactionFilter.of(null, null, null, null, null, null, "x".repeat(101), null))
                .isInstanceOf(BadRequestException.class);
    }

    @Test
    void searchMatchesPercentAndUnderscoreLiterally() {
        assertThat(TransactionFilter.escapeLike("evt_gw%1\\")).isEqualTo("evt\\_gw\\%1\\\\");
        SqlWhere where = TransactionFilter.of(null, null, null, null, null, null, "gw_curr", null).where();
        assertThat(where.params().getValue("q")).isEqualTo("%gw\\_curr%");
    }

    @Test
    void sortComesOnlyFromTheAllowList() {
        assertThat(TransactionSort.parse(null).orderBy())
                .isEqualTo(" ORDER BY c.event_timestamp DESC NULLS LAST, c.event_id ASC");
        assertThat(TransactionSort.parse("amount,asc").orderBy())
                .isEqualTo(" ORDER BY c.amount_currency ASC NULLS LAST, c.amount_value ASC NULLS LAST, c.event_id ASC");
        assertThat(TransactionSort.parse("merchantId").ascending()).isFalse();
        assertThatThrownBy(() -> TransactionSort.parse("amount_value")).isInstanceOf(BadRequestException.class);
        assertThatThrownBy(() -> TransactionSort.parse("amount;DROP TABLE x")).isInstanceOf(BadRequestException.class);
        assertThatThrownBy(() -> TransactionSort.parse("amount,sideways")).isInstanceOf(BadRequestException.class);
        assertThatThrownBy(() -> TransactionSort.parse("amount,asc,x")).isInstanceOf(BadRequestException.class);
    }
}
