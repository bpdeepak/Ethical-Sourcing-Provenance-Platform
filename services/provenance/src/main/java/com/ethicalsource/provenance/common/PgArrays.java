package com.ethicalsource.provenance.common;

import java.util.Collection;
import java.util.UUID;
import java.util.stream.Collectors;

/** Binds a whole id set as one uuid[] parameter, so the 32767 bind-parameter limit never applies. */
public final class PgArrays {

    private PgArrays() {}

    /** Array literal; use as {@code IN (SELECT unnest(CAST(:ids AS uuid[])))}; ANY is linear per row. */
    public static String uuids(Collection<UUID> ids) {
        return ids.stream().map(UUID::toString).collect(Collectors.joining(",", "{", "}"));
    }
}
