package com.ethicalsource.compliance.rules.events;

import java.time.Instant;
import java.util.Map;
import java.util.UUID;
import org.jspecify.annotations.Nullable;
import org.springframework.modulith.events.Externalized;

@Externalized("compliance.events.v1::#{supplierId()}")
public record RuleViolated(UUID eventId, Instant occurredAt, UUID violationId, UUID ruleId, String ruleType,
        String supplierId, String severity, boolean affectsTrust, @Nullable UUID sourceEventId,
        Map<String, Object> evidence) {}
