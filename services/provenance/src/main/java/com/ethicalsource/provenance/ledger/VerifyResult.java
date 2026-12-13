package com.ethicalsource.provenance.ledger;

import java.util.UUID;
import org.jspecify.annotations.Nullable;

public record VerifyResult(boolean valid, @Nullable Integer eventsChecked, @Nullable Broken firstBroken) {

    public static final String HASH_MISMATCH = "HASH_MISMATCH";
    public static final String PREV_HASH_MISMATCH = "PREV_HASH_MISMATCH";
    public static final String HEAD_MISMATCH = "HEAD_MISMATCH";

    public VerifyResult withoutCount() {
        return new VerifyResult(valid, null, firstBroken);
    }

    public record Broken(UUID eventId, String reason) {}
}
