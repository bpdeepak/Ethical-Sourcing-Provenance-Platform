package com.ethicalsource.notification.inbox.web;

import com.ethicalsource.platform.web.PlatformException;
import org.springframework.http.HttpStatus;

class InvalidPreferenceException extends PlatformException {

    InvalidPreferenceException(String detail) {
        super(HttpStatus.BAD_REQUEST, "validation-failed", detail);
    }
}
