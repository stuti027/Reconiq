package com.reconiq.reporting.investigations;

/** Contract 1.4: one grouped count, {"key": "DELIVERED", "count": 2}. */
public record CountGroup(String key, long count) {
}
