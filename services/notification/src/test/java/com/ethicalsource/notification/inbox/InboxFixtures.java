package com.ethicalsource.notification.inbox;

import java.time.Instant;
import java.util.UUID;

final class InboxFixtures {

    static final String API = "/api/notifications";

    private InboxFixtures() {}

    static UUID add(NotificationStore store, Audience audience) {
        return store.add(new NewNotification(UUID.randomUUID(), audience, NotificationKind.ALERT_RAISED, "HIGH",
                "title", "body", "alert", "A-1", "SUP-002", Instant.parse("2026-01-01T00:00:00Z"))).orElseThrow();
    }
}
