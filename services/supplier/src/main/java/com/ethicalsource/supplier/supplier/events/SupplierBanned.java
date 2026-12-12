package com.ethicalsource.supplier.supplier.events;

import java.time.Instant;
import java.util.UUID;
import org.springframework.modulith.events.Externalized;

@Externalized("supplier.events.v1::#{supplierId()}")
public record SupplierBanned(UUID eventId, Instant occurredAt, String supplierId, String reason, boolean automatic) {}
