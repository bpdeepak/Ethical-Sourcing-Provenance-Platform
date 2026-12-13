package com.ethicalsource.supplier.certificate.events;

import java.time.Instant;
import java.time.LocalDate;
import java.util.UUID;
import org.springframework.modulith.events.Externalized;

@Externalized("supplier.events.v1::#{supplierId()}")
public record CertificateExpired(UUID eventId, Instant occurredAt, UUID certificateId, String supplierId,
        String standard, LocalDate validTo) {}
