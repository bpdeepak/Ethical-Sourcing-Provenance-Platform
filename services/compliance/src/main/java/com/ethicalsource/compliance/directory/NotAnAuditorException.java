package com.ethicalsource.compliance.directory;

import com.ethicalsource.platform.web.PlatformException;
import org.springframework.http.HttpStatus;

/** The user is unknown or does not hold the auditor role. */
public class NotAnAuditorException extends PlatformException {

    public NotAnAuditorException(String userId) {
        super(HttpStatus.UNPROCESSABLE_CONTENT, "not-an-auditor", "User " + userId + " is not an auditor");
    }
}
