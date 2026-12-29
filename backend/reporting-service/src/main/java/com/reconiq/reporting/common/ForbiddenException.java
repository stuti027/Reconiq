package com.reconiq.reporting.common;

/** Becomes HTTP 403 {"error": message}. */
public class ForbiddenException extends RuntimeException {

    public ForbiddenException(String message) {
        super(message);
    }
}
