package com.ethicalsource.compliance.directory;

import com.ethicalsource.platform.web.PlatformException;
import org.springframework.http.HttpStatus;

/** Keycloak could not be read, so the auditor list is unknown. */
public class DirectoryUnavailableException extends PlatformException {

    public DirectoryUnavailableException(Throwable cause) {
        super(HttpStatus.SERVICE_UNAVAILABLE, "directory-unavailable",
                "The auditor directory is unavailable; retry shortly");
        initCause(cause);
    }
}
