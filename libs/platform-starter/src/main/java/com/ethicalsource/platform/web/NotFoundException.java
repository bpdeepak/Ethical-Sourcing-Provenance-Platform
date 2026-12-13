package com.ethicalsource.platform.web;

import org.springframework.http.HttpStatus;

/** The requested resource does not exist. */
public class NotFoundException extends PlatformException {

    public NotFoundException(String detail) {
        super(HttpStatus.NOT_FOUND, "not-found", detail);
    }
}
