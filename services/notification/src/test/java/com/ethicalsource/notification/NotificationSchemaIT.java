package com.ethicalsource.notification;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.dao.DataIntegrityViolationException;

class NotificationSchemaIT extends NotificationIT {

    @Test
    void oneNotificationPerEventAndAudience() {
        var event = UUID.randomUUID();
        insert(event, "OFFICER", "", "ALERT_RAISED", "HIGH");
        insert(event, "SUPPLIER", "s-1", "AUDIT_CLOSED", null);
        insert(event, "USER", "s-1", "AUDIT_ASSIGNED", null);

        assertThatThrownBy(() -> insert(event, "OFFICER", "", "ALERT_RAISED", "HIGH"))
                .isInstanceOf(DataIntegrityViolationException.class);
    }

    @ParameterizedTest
    @CsvSource({
            "EVERYONE, x,   ALERT_RAISED, HIGH",
            "OFFICER,  '',  UNKNOWN,      HIGH",
            "OFFICER,  '',  ALERT_RAISED, URGENT",
            "OFFICER,  s-1, ALERT_RAISED, HIGH",
            "SUPPLIER, '',  AUDIT_CLOSED, HIGH"})
    void badNotificationValuesAreRefused(String audienceType, String audienceKey, String kind, String severity) {
        assertThatThrownBy(() -> insert(UUID.randomUUID(), audienceType, audienceKey, kind, severity))
                .isInstanceOf(DataIntegrityViolationException.class);
    }

    @Test
    void badPreferenceAndEmailJobValuesAreRefused() {
        var notification = insert(UUID.randomUUID(), "OFFICER", "", "ALERT_RAISED", "HIGH");

        assertThatThrownBy(() -> jdbc.sql("""
                INSERT INTO preference (user_id, email_enabled, min_severity, updated_at)
                VALUES ('u', true, 'URGENT', now())""").update())
                .isInstanceOf(DataIntegrityViolationException.class);
        assertThatThrownBy(() -> jdbc.sql("""
                INSERT INTO email_job (notification_id, status, next_attempt_at) VALUES (:id, 'SENT', now())""")
                .param("id", notification).update())
                .isInstanceOf(DataIntegrityViolationException.class);
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "UPDATE action_log SET action = 'x.y'",
            "DELETE FROM action_log",
            "TRUNCATE action_log"})
    void actionLogIsAppendOnly(String change) {
        jdbc.sql("""
                INSERT INTO action_log (event_id, actor_id, actor_roles, actor_supplier_id, action,
                    subject_type, subject_id, occurred_at, recorded_at)
                VALUES (gen_random_uuid(), 'u', ARRAY['officer', 'auditor'], NULL, 'audit.closed',
                    'audit', 'a-1', now(), now())""").update();

        assertThatThrownBy(() -> jdbc.sql(change).update()).hasStackTraceContaining("action log is append-only");
        assertThat(jdbc.sql("SELECT action FROM action_log").query(String.class).list())
                .containsExactly("audit.closed");
    }

    private UUID insert(UUID event, String audienceType, String audienceKey, String kind, String severity) {
        var id = UUID.randomUUID();
        jdbc.sql("""
                INSERT INTO notification (id, source_event_id, audience_type, audience_key, kind, severity, title,
                    body, subject_type, subject_id, occurred_at, created_at)
                VALUES (:id, :event, :type, :key, :kind, :severity, 't', 'b', 'audit', 'a-1', now(), now())""")
                .param("id", id).param("event", event).param("type", audienceType).param("key", audienceKey)
                .param("kind", kind).param("severity", severity).update();
        return id;
    }
}
