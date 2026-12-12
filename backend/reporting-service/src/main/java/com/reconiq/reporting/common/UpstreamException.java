package com.reconiq.reporting.common;

import org.springframework.http.HttpStatus;

/** A dependent service failed. Contract 1.6 uses 502 for an error reply and 504 for a timeout. */
public class UpstreamException extends RuntimeException {

    private final HttpStatus status;

    public UpstreamException(HttpStatus status, String message) {
        super(message);
        this.status = status;
    }

    public HttpStatus status() {
        return status;
    }
}
