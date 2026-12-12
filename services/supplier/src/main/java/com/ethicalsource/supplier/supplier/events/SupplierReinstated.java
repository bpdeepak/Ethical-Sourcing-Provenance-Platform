package com.ethicalsource.supplier.supplier.events;

import java.time.Instant;
import java.util.UUID;

public record SupplierReinstated(UUID eventId, Instant occurredAt, String supplierId, String reason) {}
