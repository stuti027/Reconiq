package com.reconiq.reporting.common;

/** Becomes HTTP 503 {"error": message}: the table an endpoint needs doesn't exist yet. */
public class SourceNotReadyException extends RuntimeException {

    public SourceNotReadyException(String message) {
        super(message);
    }
}
