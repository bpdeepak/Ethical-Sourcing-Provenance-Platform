package com.ethicalsource.notification.inbox;

import static org.assertj.core.api.Assertions.assertThat;

import com.ethicalsource.notification.NotificationIT;
import java.sql.Connection;
import java.sql.SQLException;
import java.sql.Statement;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import javax.sql.DataSource;
import org.apache.kafka.clients.consumer.ConsumerConfig;
import org.apache.kafka.clients.consumer.KafkaConsumer;
import org.apache.kafka.common.serialization.StringDeserializer;
import org.junit.jupiter.api.Test;
import org.postgresql.PGConnection;
import org.postgresql.PGNotification;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.kafka.autoconfigure.KafkaConnectionDetails;
import org.springframework.kafka.core.KafkaTemplate;

class NotificationEventsIT extends NotificationIT {

    private static final String COMPLIANCE = "compliance.events.v1";
    private static final String SUPPLIERS = "supplier.events.v1";
    private static final String DLT = COMPLIANCE + ".notification-service-dlt";

    @Autowired private DataSource dataSource;
    @Autowired private KafkaConnectionDetails kafka;
    @Autowired private KafkaTemplate<Object, Object> template;

    @Test
    void auditScheduledGivesTwoRowsWrittenAndQueuedTogether() {
        var id = UUID.randomUUID();

        publish(COMPLIANCE, "SUP-001", auditScheduled(id, Instant.now()));

        await().untilAsserted(() -> assertThat(rows(id)).isEqualTo(2));
        // one inserting transaction id means one transaction
        assertThat(count("SELECT count(DISTINCT xmin::text) FROM notification WHERE source_event_id = ?", id))
                .isEqualTo(1);
        assertThat(emailJobs(id)).isEqualTo(2);
    }

    @Test
    void redeliveryAddsNoRowNoSignalAndNoEmailJob() throws SQLException {
        var id = UUID.randomUUID();
        var next = UUID.randomUUID();
        try (Connection listener = dataSource.getConnection(); Statement sql = listener.createStatement()) {
            sql.execute("LISTEN esp_notification");
            var event = auditScheduled(id, Instant.now());

            publish(COMPLIANCE, "SUP-001", event);
            publish(COMPLIANCE, "SUP-001", event);
            publish(COMPLIANCE, "SUP-001", auditScheduled(next, Instant.now()));
            await().untilAsserted(() -> assertThat(rows(next)).isEqualTo(2));

            assertThat(rows(id)).isEqualTo(2);
            assertThat(emailJobs(id)).isEqualTo(2);
            var ids = jdbc.sql("SELECT id::text FROM notification").query(String.class).list();
            assertThat(signals(listener)).containsExactlyInAnyOrderElementsOf(ids);
            sql.execute("UNLISTEN *");
        }
    }

    @Test
    void eventOlderThanTheLimitIsNotEmailed() {
        var id = UUID.randomUUID();

        publish(COMPLIANCE, "SUP-001", auditScheduled(id, Instant.now().minus(Duration.ofHours(2))));

        await().untilAsserted(() -> assertThat(rows(id)).isEqualTo(2));
        assertThat(emailJobs(id)).isZero();
    }

    @Test
    void supplierTopicIsListenedToAndALongReasonIsKept() {
        var id = UUID.randomUUID();
        var reason = "x".repeat(10_000);

        publish(SUPPLIERS, "SUP-001", envelope(id, "supplier.SupplierBanned", Instant.now(),
                "{\"supplierId\":\"SUP-001\",\"reason\":\"%s\",\"automatic\":false}".formatted(reason)));

        await().untilAsserted(() -> assertThat(rows(id)).isEqualTo(1));
        assertThat(jdbc.sql("SELECT body FROM notification").query(String.class).single())
                .isEqualTo("Reason: " + reason);
    }

    @Test
    void unknownTypeIsDeadLetteredAndTheNextEventIsProcessed() {
        var key = "unknown-" + UUID.randomUUID();
        var next = UUID.randomUUID();

        publish(COMPLIANCE, key, envelope(UUID.randomUUID(), "compliance.Invented", Instant.now(), "{}"));
        publish(COMPLIANCE, key, auditScheduled(next, Instant.now()));

        await().untilAsserted(() -> assertThat(rows(next)).isEqualTo(2));
        await().untilAsserted(() -> assertThat(keysOn(DLT)).contains(key));
    }

    @Test
    void recordWithoutAValueIsDeadLetteredWithoutRetries() {
        var key = "null-" + UUID.randomUUID();

        template.send(COMPLIANCE, key, null).join();

        await().untilAsserted(() -> assertThat(keysOn(DLT)).contains(key));
        assertThat(keysOn(COMPLIANCE + ".notification-service-retry-0")).doesNotContain(key);
    }

    private static String auditScheduled(UUID eventId, Instant at) {
        return envelope(eventId, "compliance.AuditScheduled", at, """
                {"auditId":"%s","supplierId":"SUP-001","siteId":null,"standard":"SA8000",
                 "auditorId":"%s","dueDate":"2027-01-15"}""".formatted(UUID.randomUUID(), UUID.randomUUID()));
    }

    private static String envelope(UUID eventId, String type, Instant at, String payload) {
        return """
                {"eventId":"%s","type":"%s","version":1,"occurredAt":"%s","producer":"test",
                 "subject":"SUP-001","payload":%s}""".formatted(eventId, type, at, payload);
    }

    private long rows(UUID eventId) {
        return count("SELECT count(*) FROM notification WHERE source_event_id = ?", eventId);
    }

    private long emailJobs(UUID eventId) {
        return count("SELECT count(*) FROM email_job j JOIN notification n ON n.id = j.notification_id "
                + "WHERE n.source_event_id = ?", eventId);
    }

    private long count(String sql, UUID eventId) {
        return jdbc.sql(sql).param(eventId).query(Long.class).single();
    }

    // Reads for a fixed window, so an extra signal is seen too
    private static List<String> signals(Connection connection) throws SQLException {
        var pg = connection.unwrap(PGConnection.class);
        var payloads = new ArrayList<String>();
        for (int i = 0; i < 10; i++) {
            for (PGNotification n : pg.getNotifications(100)) {
                payloads.add(n.getParameter());
            }
        }
        return payloads;
    }

    private List<String> keysOn(String topic) {
        var props = Map.<String, Object>of(
                ConsumerConfig.BOOTSTRAP_SERVERS_CONFIG, kafka.getBootstrapServers(),
                ConsumerConfig.GROUP_ID_CONFIG, "it-" + UUID.randomUUID(),
                ConsumerConfig.AUTO_OFFSET_RESET_CONFIG, "earliest");
        var keys = new ArrayList<String>();
        try (var consumer = new KafkaConsumer<>(props, new StringDeserializer(), new StringDeserializer())) {
            consumer.subscribe(List.of(topic));
            for (int i = 0; i < 6; i++) {
                consumer.poll(Duration.ofMillis(500)).forEach(r -> keys.add(r.key()));
            }
        }
        return keys;
    }
}
