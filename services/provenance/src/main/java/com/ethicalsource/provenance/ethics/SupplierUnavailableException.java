package com.ethicalsource.provenance.ethics;

import com.ethicalsource.platform.web.PlatformException;
import org.springframework.http.HttpStatus;

/** Eligibility could not be established, so the write fails closed. */
public class SupplierUnavailableException extends PlatformException {

    public SupplierUnavailableException() {
        super(HttpStatus.SERVICE_UNAVAILABLE, "supplier-unavailable",
                "Eligibility could not be checked; retry shortly");
    }
}
