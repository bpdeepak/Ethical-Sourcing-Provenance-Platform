package com.ethicalsource.supplier.supplier.events;

import java.time.Instant;
import java.util.UUID;
import org.springframework.modulith.events.Externalized;

@Externalized("supplier.events.v1::#{supplierId()}")
public record SupplierApproved(UUID eventId, Instant occurredAt, String supplierId) {}
