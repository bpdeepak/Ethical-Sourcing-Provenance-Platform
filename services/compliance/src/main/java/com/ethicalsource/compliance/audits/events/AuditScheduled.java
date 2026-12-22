package com.ethicalsource.compliance.audits.events;

import java.time.Instant;
import java.time.LocalDate;
import java.util.UUID;
import org.jspecify.annotations.Nullable;
import org.springframework.modulith.events.Externalized;

@Externalized("compliance.events.v1::#{supplierId()}")
public record AuditScheduled(UUID eventId, Instant occurredAt, UUID auditId, String supplierId,
        @Nullable String siteId, String standard, String auditorId, LocalDate dueDate) {}
