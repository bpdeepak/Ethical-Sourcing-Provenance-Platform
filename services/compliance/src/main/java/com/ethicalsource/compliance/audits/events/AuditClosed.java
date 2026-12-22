package com.ethicalsource.compliance.audits.events;

import java.time.Instant;
import java.util.UUID;
import org.springframework.modulith.events.Externalized;

@Externalized("compliance.events.v1::#{supplierId()}")
public record AuditClosed(UUID eventId, Instant occurredAt, UUID auditId, String supplierId, String standard,
        String outcome, int minor, int major, int critical) {}
