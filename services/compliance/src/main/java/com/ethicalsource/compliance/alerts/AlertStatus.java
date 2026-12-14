package com.ethicalsource.compliance.alerts;

public enum AlertStatus {
    OPEN,
    ACKNOWLEDGED,
    RESOLVED,
    DISMISSED;

    /** Live alerts block a new one for the same rule and subject. */
    public boolean live() {
        return this == OPEN || this == ACKNOWLEDGED;
    }
}
