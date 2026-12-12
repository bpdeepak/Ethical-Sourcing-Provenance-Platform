package com.ethicalsource.supplier.trust.web;

import com.ethicalsource.supplier.supplier.TrustCause;
import com.ethicalsource.supplier.trust.TrustChange;
import java.time.Instant;
import java.util.UUID;

public record TrustChangeResponse(UUID id, int previousScore, int newScore, int delta, TrustCause cause,
        String reason, Instant createdAt) {

    static TrustChangeResponse of(TrustChange c) {
        return new TrustChangeResponse(c.id(), c.previousScore(), c.newScore(), c.delta(), c.cause(), c.reason(),
                c.createdAt());
    }
}
