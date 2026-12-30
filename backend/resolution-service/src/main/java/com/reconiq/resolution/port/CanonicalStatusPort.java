package com.reconiq.resolution.port;

import java.util.List;

public interface CanonicalStatusPort {

    /**
     * Whether all canonical rows the ids name report the same final status: all COMPLETED or all FAILED.
     *
     * @param transactionIds the same ids as in {@link CanonicalAmountPort}
     * @return false when the statuses differ, are PENDING or UNKNOWN, or an id is unknown or ambiguous
     */
    boolean haveSameFinalStatus(List<String> transactionIds);
}
