package com.ethicalsource.notification.inbox;

import java.time.Clock;
import java.time.Duration;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.Optional;
import java.util.UUID;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

@Component
class NotificationStore {

    private final JdbcClient jdbc;
    private final Clock clock;
    private final Duration emailMaxAge;

    NotificationStore(JdbcClient jdbc, Clock clock, @Value("${esp.email.max-age}") Duration emailMaxAge) {
        this.jdbc = jdbc;
        this.clock = clock;
        this.emailMaxAge = emailMaxAge;
    }

    /** Returns the new id, or empty when this event already told this audience. */
    @Transactional
    Optional<UUID> add(NewNotification n) {
        var id = UUID.randomUUID();
        // milliseconds, so a client's date type cannot shorten createdAt and miss the row in read-all
        var now = clock.instant().truncatedTo(ChronoUnit.MILLIS);
        int added = jdbc.sql("""
                INSERT INTO notification (id, source_event_id, audience_type, audience_key, kind, severity, title,
                        body, subject_type, subject_id, supplier_id, occurred_at, created_at)
                VALUES (:id, :source, :audienceType, :audienceKey, :kind, :severity, :title,
                        :body, :subjectType, :subjectId, :supplierId, :occurredAt, :createdAt)
                ON CONFLICT (source_event_id, audience_type, audience_key) DO NOTHING""")
                .param("id", id)
                .param("source", n.sourceEventId())
                .param("audienceType", n.audience().type().name())
                .param("audienceKey", n.audience().key())
                .param("kind", n.kind().name())
                .param("severity", n.severity())
                .param("title", n.title())
                .param("body", n.body())
                .param("subjectType", n.subjectType())
                .param("subjectId", n.subjectId())
                .param("supplierId", n.supplierId())
                .param("occurredAt", n.occurredAt().atOffset(ZoneOffset.UTC))
                .param("createdAt", now.atOffset(ZoneOffset.UTC))
                .update();
        if (added == 0) {
            return Optional.empty();
        }
        // Postgres delivers it on commit, so a listener never sees a row that was rolled back
        jdbc.sql("SELECT pg_notify('esp_notification', :id)").param("id", id.toString()).query().singleRow();
        if (!n.occurredAt().isBefore(now.minus(emailMaxAge))) {
            jdbc.sql("INSERT INTO email_job (notification_id, next_attempt_at) VALUES (:id, :now)")
                    .param("id", id)
                    .param("now", now.atOffset(ZoneOffset.UTC))
                    .update();
        }
        return Optional.of(id);
    }
}
