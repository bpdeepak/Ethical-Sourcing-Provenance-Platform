package com.ethicalsource.notification.inbox;

import java.time.Instant;
import java.util.UUID;
import org.jspecify.annotations.Nullable;

public record NotificationResponse(UUID id, NotificationKind kind, @Nullable Severity severity, String title,
        String body, String subjectType, String subjectId, @Nullable String supplierId, Instant occurredAt,
        Instant createdAt, boolean read) {}
