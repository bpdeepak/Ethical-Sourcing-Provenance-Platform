package com.ethicalsource.provenance.common;

import com.ethicalsource.platform.web.PlatformException;
import org.springframework.http.HttpStatus;

/** The request is well-formed but a value is not acceptable. */
public class InvalidRequestException extends PlatformException {

    public InvalidRequestException(String detail) {
        super(HttpStatus.BAD_REQUEST, "validation-failed", detail);
    }
}
