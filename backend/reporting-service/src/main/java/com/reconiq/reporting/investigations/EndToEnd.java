package com.reconiq.reporting.investigations;

/** Contract 3.1: finished_at - received_at, in whole seconds. */
public record EndToEnd(long medianSeconds, long maxSeconds) {
}
