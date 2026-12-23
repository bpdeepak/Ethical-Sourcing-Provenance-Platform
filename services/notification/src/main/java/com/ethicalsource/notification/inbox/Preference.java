package com.ethicalsource.notification.inbox;

public record Preference(boolean emailEnabled, Severity minSeverity) {

    public static final Preference DEFAULT = new Preference(true, Severity.HIGH);
}
