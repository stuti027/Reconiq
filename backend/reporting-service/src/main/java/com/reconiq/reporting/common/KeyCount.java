package com.reconiq.reporting.common;

/** Contract 1.4: one entry of a grouped count, e.g. {"key": "BANK", "count": 91}. */
public record KeyCount(String key, long count) {
}
