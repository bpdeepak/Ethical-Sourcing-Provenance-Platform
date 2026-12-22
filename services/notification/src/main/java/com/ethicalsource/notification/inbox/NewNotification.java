package com.ethicalsource.notification.inbox;

import java.time.Instant;
import java.util.UUID;
import org.jspecify.annotations.Nullable;

record NewNotification(UUID sourceEventId, Audience audience, NotificationKind kind, @Nullable String severity,
        String title, String body, String subjectType, String subjectId, String supplierId, Instant occurredAt) {}
