package com.ethicalsource.platform.security;

import java.util.Locale;
import java.util.Optional;

/** Realm roles the platform understands; other Keycloak roles are ignored. */
public enum Role {
    OFFICER,
    SUPPLIER,
    AUDITOR,
    SERVICE;

    public static Optional<Role> fromClaim(String value) {
        if (value == null) {
            return Optional.empty();
        }
        try {
            return Optional.of(valueOf(value.toUpperCase(Locale.ROOT)));
        } catch (IllegalArgumentException e) {
            return Optional.empty();
        }
    }
}
