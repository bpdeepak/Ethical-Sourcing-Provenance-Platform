package com.ethicalsource.compliance.rules;

import com.ethicalsource.platform.web.PlatformException;
import org.springframework.http.HttpStatus;

/** The rule's parameters do not fit its type. */
public class InvalidRuleException extends PlatformException {

    public InvalidRuleException(String detail) {
        super(HttpStatus.BAD_REQUEST, "validation-failed", detail);
    }
}
