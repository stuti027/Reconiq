package com.reconiq.reporting.common;

import java.math.BigDecimal;
import java.math.RoundingMode;

/** Contract 1.4: a rate from 0 to 1, rounded to 4 decimals. */
public final class Rates {

    private Rates() {
    }

    public static double ratio(long part, long total) {
        return BigDecimal.valueOf(part).divide(BigDecimal.valueOf(total), 4, RoundingMode.HALF_UP).doubleValue();
    }
}
