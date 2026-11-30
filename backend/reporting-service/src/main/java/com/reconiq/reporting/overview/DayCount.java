package com.reconiq.reporting.overview;

import java.time.LocalDate;

/** One point of "transactions per day": an IST calendar day ("2026-08-20") and its count. */
public record DayCount(LocalDate day, long count) {
}
