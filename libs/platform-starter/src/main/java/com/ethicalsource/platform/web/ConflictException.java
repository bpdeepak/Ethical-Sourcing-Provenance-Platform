package com.ethicalsource.platform.web;

import org.springframework.http.HttpStatus;

/** The request conflicts with current state; the caller picks the problem type. */
public class ConflictException extends PlatformException {

    public ConflictException(String errorType, String detail) {
        super(HttpStatus.CONFLICT, errorType, detail);
    }
}
