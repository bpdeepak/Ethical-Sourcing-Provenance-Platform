package com.ethicalsource.platform.web;

import org.springframework.http.HttpStatus;

/** Caller is authenticated but not allowed to do this. */
public class ForbiddenException extends PlatformException {

    public ForbiddenException(String detail) {
        super(HttpStatus.FORBIDDEN, "forbidden", detail);
    }
}
