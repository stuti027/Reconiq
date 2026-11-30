package com.reconiq.reporting.common;

import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;

/**
 * A WHERE clause on normalization.canonical_transactions (alias {@code c}) with its bound parameters.
 * {@code sql} is "" when there is no condition, otherwise it starts with " WHERE ".
 */
public record SqlWhere(String sql, MapSqlParameterSource params) {
}
