package com.ethicalsource.provenance.lineage;

import com.ethicalsource.platform.web.PlatformException;
import org.springframework.http.HttpStatus;

/** A trace or verify would touch more assets than the configured cap, or run past its time budget. */
public class GraphTooLargeException extends PlatformException {

    public GraphTooLargeException(String detail) {
        super(HttpStatus.UNPROCESSABLE_CONTENT, "graph-too-large", detail);
    }
}
