package com.reconiq.reporting.common;

/** Becomes HTTP 422 {"error": message}. */
public class UnprocessableException extends RuntimeException {

    public UnprocessableException(String message) {
        super(message);
    }
}
