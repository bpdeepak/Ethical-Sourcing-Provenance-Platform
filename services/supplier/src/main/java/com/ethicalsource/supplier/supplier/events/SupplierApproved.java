package com.ethicalsource.supplier.supplier.events;

import java.time.Instant;
import java.util.UUID;

public record SupplierApproved(UUID eventId, Instant occurredAt, String supplierId) {}
