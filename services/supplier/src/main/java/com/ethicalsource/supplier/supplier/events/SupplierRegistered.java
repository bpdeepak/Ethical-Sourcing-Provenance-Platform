package com.ethicalsource.supplier.supplier.events;

import java.time.Instant;
import java.util.UUID;

public record SupplierRegistered(UUID eventId, Instant occurredAt, String supplierId, String name, String country) {}
