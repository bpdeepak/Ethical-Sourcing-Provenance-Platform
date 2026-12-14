package com.ethicalsource.compliance.alerts.events;

import java.time.Instant;
import java.util.UUID;
import org.springframework.modulith.events.Externalized;

@Externalized("compliance.events.v1::#{supplierId()}")
public record AlertRaised(UUID eventId, Instant occurredAt, UUID alertId, UUID ruleId, String ruleType,
        String supplierId, String severity, String title, UUID violationId) {}
