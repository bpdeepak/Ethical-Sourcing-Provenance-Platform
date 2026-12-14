package com.ethicalsource.compliance.audits;

import com.ethicalsource.platform.web.PlatformException;
import org.springframework.http.HttpStatus;

/** The request is well formed but breaks a business rule (422). */
public class UnprocessableException extends PlatformException {

    public UnprocessableException(String errorType, String detail) {
        super(HttpStatus.UNPROCESSABLE_CONTENT, errorType, detail);
    }
}
