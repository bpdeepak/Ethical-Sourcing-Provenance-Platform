package com.ethicalsource.supplier.trust;

import com.ethicalsource.supplier.supplier.TrustCause;
import java.time.Instant;
import java.util.UUID;

/** One row of a supplier's trust score history. */
public record TrustChange(UUID id, int previousScore, int newScore, int delta, TrustCause cause, String reason,
        Instant createdAt) {}
