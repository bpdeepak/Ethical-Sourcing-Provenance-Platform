package com.ethicalsource.provenance.ledger;

import java.util.UUID;
import org.jspecify.annotations.Nullable;

public record VerifyResult(boolean valid, int eventsChecked, @Nullable Broken firstBroken) {

    public static final String HASH_MISMATCH = "HASH_MISMATCH";
    public static final String PREV_HASH_MISMATCH = "PREV_HASH_MISMATCH";
    public static final String HEAD_MISMATCH = "HEAD_MISMATCH";

    public record Broken(UUID eventId, String reason) {}
}
