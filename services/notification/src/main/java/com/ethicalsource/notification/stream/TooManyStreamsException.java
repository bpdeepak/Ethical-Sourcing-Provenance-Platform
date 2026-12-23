package com.ethicalsource.notification.stream;

import com.ethicalsource.platform.web.PlatformException;
import org.springframework.http.HttpStatus;

public class TooManyStreamsException extends PlatformException {

    TooManyStreamsException(int limit) {
        super(HttpStatus.TOO_MANY_REQUESTS, "too-many-streams",
                "At most %d streams per user can be open at once".formatted(limit));
    }
}
