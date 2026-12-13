package com.ethicalsource.provenance.lineage;

import com.ethicalsource.platform.web.PlatformException;
import org.springframework.http.HttpStatus;

/** A trace or verify ran past its time budget; the graph may be fine, so the caller can retry. */
public class TraceTimeoutException extends PlatformException {

    public TraceTimeoutException(String detail) {
        super(HttpStatus.SERVICE_UNAVAILABLE, "trace-timeout", detail);
    }
}
