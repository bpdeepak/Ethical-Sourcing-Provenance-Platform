package com.ethicalsource.platform.web;

import org.springframework.http.HttpStatus;

/** Domain failure that maps to a specific HTTP status and problem type. */
public abstract class PlatformException extends RuntimeException {

    private final HttpStatus status;
    private final String errorType;

    protected PlatformException(HttpStatus status, String errorType, String detail) {
        super(detail);
        this.status = status;
        this.errorType = errorType;
    }

    public HttpStatus status() {
        return status;
    }

    public String errorType() {
        return errorType;
    }
}
