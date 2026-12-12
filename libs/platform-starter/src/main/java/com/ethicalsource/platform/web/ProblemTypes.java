package com.ethicalsource.platform.web;

import java.net.URI;

/** Base of every problem `type` URI, shared by all error responses. */
public final class ProblemTypes {

    public static final String BASE = "https://errors.ethicalsource.dev/";

    private ProblemTypes() {}

    public static URI of(String errorType) {
        return URI.create(BASE + errorType);
    }
}
