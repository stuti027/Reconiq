package com.reconiq.reporting.anomalies;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;

import com.reconiq.reporting.common.BadRequestException;
import com.reconiq.reporting.common.SqlWhere;

/** Filters of contract 3.4.2 as a WHERE clause on the latest result (alias a) and its transaction (alias c). */
public record AnomalyFilter(Boolean flagged, String pattern, String q) {

    static final int MAX_LENGTH = 100;

    public static AnomalyFilter of(Boolean flagged, String pattern, String q) {
        String code = clean("pattern", pattern);
        return new AnomalyFilter(flagged, code == null ? null : code.toUpperCase(Locale.ROOT), clean("q", q));
    }

    public SqlWhere where() {
        List<String> conditions = new ArrayList<>();
        MapSqlParameterSource params = new MapSqlParameterSource();
        if (flagged != null) {
            conditions.add("a.is_anomaly = :flagged");
            params.addValue("flagged", flagged);
        }
        if (pattern != null) {
            conditions.add("a.pattern_codes @> to_jsonb(CAST(:pattern AS text))");
            params.addValue("pattern", pattern);
        }
        if (q != null) {
            // strpos, not LIKE: % and _ are ordinary characters here.
            conditions.add("(strpos(lower(c.event_id), :q) > 0 OR strpos(lower(c.transaction_id), :q) > 0"
                    + " OR strpos(lower(c.merchant_id), :q) > 0)");
            params.addValue("q", q.toLowerCase(Locale.ROOT));
        }
        return new SqlWhere(conditions.isEmpty() ? "" : " WHERE " + String.join(" AND ", conditions), params);
    }

    private static String clean(String name, String value) {
        if (value == null || value.isBlank()) {
            return null;
        }
        String trimmed = value.trim();
        if (trimmed.length() > MAX_LENGTH) {
            throw new BadRequestException(name + " may be at most " + MAX_LENGTH + " characters");
        }
        return trimmed;
    }
}
