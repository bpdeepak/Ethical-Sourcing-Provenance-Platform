package com.ethicalsource.supplier.certificate.events;

import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;
import org.springframework.modulith.events.Externalized;

@Externalized("supplier.events.v1::#{supplierId()}")
public record CertificateVerified(UUID eventId, Instant occurredAt, UUID certificateId, String supplierId,
        String standard, List<String> materials, LocalDate validFrom, LocalDate validTo) {}
