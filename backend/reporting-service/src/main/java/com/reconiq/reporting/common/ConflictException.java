package com.reconiq.reporting.common;

/** Becomes HTTP 409 {"error": message}. */
public class ConflictException extends RuntimeException {

    public ConflictException(String message) {
        super(message);
    }
}
