package com.ethicalsource.supplier.supplier.events;

import com.ethicalsource.supplier.supplier.TrustCause;
import java.time.Instant;
import java.util.UUID;
import org.springframework.modulith.events.Externalized;

@Externalized("supplier.events.v1::#{supplierId()}")
public record TrustScoreChanged(UUID eventId, Instant occurredAt, String supplierId, int previousScore,
        int newScore, String reason, TrustCause cause) {}
