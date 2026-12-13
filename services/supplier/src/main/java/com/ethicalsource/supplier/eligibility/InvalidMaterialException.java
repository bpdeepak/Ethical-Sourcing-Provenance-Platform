package com.ethicalsource.supplier.eligibility;

import com.ethicalsource.platform.web.PlatformException;
import org.springframework.http.HttpStatus;

class InvalidMaterialException extends PlatformException {

    InvalidMaterialException(String detail) {
        super(HttpStatus.BAD_REQUEST, "validation-failed", detail);
    }
}
