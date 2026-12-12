package com.ethicalsource.supplier.supplier.events;

import java.time.Instant;
import java.util.UUID;

public record SupplierBanned(UUID eventId, Instant occurredAt, String supplierId, String reason, boolean automatic) {}
