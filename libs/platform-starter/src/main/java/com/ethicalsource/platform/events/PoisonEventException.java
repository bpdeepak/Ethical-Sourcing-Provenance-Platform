package com.ethicalsource.platform.events;

/** The event can never be processed (malformed or contract-violating); retrying is pointless. */
public class PoisonEventException extends RuntimeException {

    public PoisonEventException(String message) {
        super(message);
    }

    public PoisonEventException(String message, Throwable cause) {
        super(message, cause);
    }
}
