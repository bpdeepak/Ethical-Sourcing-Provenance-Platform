package com.ethicalsource.notification.actions.web;

import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.jspecify.annotations.Nullable;

public record ActionResponse(UUID eventId, String actorId, List<String> actorRoles,
        @Nullable String actorSupplierId, String action, String subjectType, String subjectId,
        Instant occurredAt, Instant recordedAt) {}
