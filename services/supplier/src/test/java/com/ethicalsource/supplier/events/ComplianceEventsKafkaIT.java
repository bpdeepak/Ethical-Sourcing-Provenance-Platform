package com.ethicalsource.supplier.events;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.apache.kafka.clients.consumer.ConsumerConfig;
import org.apache.kafka.clients.consumer.KafkaConsumer;
import org.apache.kafka.clients.producer.KafkaProducer;
import org.apache.kafka.clients.producer.ProducerConfig;
import org.apache.kafka.clients.producer.ProducerRecord;
import org.apache.kafka.common.serialization.StringSerializer;
import org.apache.kafka.common.serialization.StringDeserializer;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.kafka.KafkaContainer;
import org.testcontainers.postgresql.PostgreSQLContainer;

@SpringBootTest(properties = {
        "esp.security.issuer=http://localhost:8180/realms/esp",
        "esp.security.jwk-set-uri=http://localhost:1/certs",
        "namastack.outbox.enabled=true",
        "ESP_OTEL_ENABLED=false"})
@AutoConfigureMockMvc
@Testcontainers
class ComplianceEventsKafkaIT extends KafkaOutboxITSupport {

    static final String COMPLIANCE_TOPIC = "compliance.events.v1";

    @Container
    @ServiceConnection
    static PostgreSQLContainer postgres = new PostgreSQLContainer("postgres:18-alpine");

    @Container
    @ServiceConnection
    static KafkaContainer kafka = new KafkaContainer(KAFKA_IMAGE);

    private String supplierAt70() throws Exception {
        String id = createSupplier("Audited Mill");
        approve(id);
        return id;
    }

    private void publish(String type, UUID eventId, String supplierId, String payload) {
        // The app's own template carries byte[] values, so the test produces with a plain String producer
        var props = Map.<String, Object>of(
                ProducerConfig.BOOTSTRAP_SERVERS_CONFIG, kafka.getBootstrapServers(),
                ProducerConfig.KEY_SERIALIZER_CLASS_CONFIG, StringSerializer.class,
                ProducerConfig.VALUE_SERIALIZER_CLASS_CONFIG, StringSerializer.class);
        String value = """
                {"eventId":"%s","type":"%s","version":1,"occurredAt":"%s","producer":"compliance-service",
                 "subject":"%s","payload":%s}""".formatted(eventId, type, Instant.now(), supplierId, payload);
        try (var producer = new KafkaProducer<String, String>(props)) {
            producer.send(new ProducerRecord<>(COMPLIANCE_TOPIC, supplierId, value));
            producer.flush();
        }
    }

    private static String auditClosed(String supplierId, String outcome, int minor, int major, int critical) {
        return """
                {"auditId":"%s","supplierId":"%s","standard":"SEDEX_SMETA","outcome":"%s",
                 "findings":{"minor":%d,"major":%d,"critical":%d}}"""
                .formatted(UUID.randomUUID(), supplierId, outcome, minor, major, critical);
    }

    private static String ruleViolated(String supplierId, String severity, boolean affectsTrust) {
        return """
                {"violationId":"%s","ruleId":"%s","ruleType":"TRUST_SCORE_BELOW","supplierId":"%s","severity":"%s",
                 "affectsTrust":%s,"sourceEventId":"%s","evidence":{}}"""
                .formatted(UUID.randomUUID(), UUID.randomUUID(), supplierId, severity, affectsTrust, UUID.randomUUID());
    }

    private int score(String id) {
        return jdbc.sql("SELECT trust_score FROM supplier WHERE id = :id").param("id", id).query(Integer.class)
                .single();
    }

    private long historyRows(String id) {
        return jdbc.sql("SELECT count(*) FROM trust_score_change WHERE supplier_id = :id").param("id", id)
                .query(Long.class).single();
    }

    @Test
    void failedAuditBansTheSupplierAndRedeliveryChangesNothing() throws Exception {
        String id = supplierAt70();
        UUID eventId = UUID.randomUUID();
        String payload = auditClosed(id, "FAILED", 0, 1, 1);

        publish("compliance.AuditClosed", eventId, id, payload);

        await().atMost(Duration.ofSeconds(30)).untilAsserted(() -> assertThat(score(id)).isEqualTo(35));
        assertThat(jdbc.sql("SELECT status FROM supplier WHERE id = :id").param("id", id).query(String.class).single())
                .isEqualTo("BANNED");
        var types = consume(kafka, id, 4, Duration.ofSeconds(30)).stream()
                .map(r -> json.readTree(r.value()).get("type").asString()).toList();
        assertThat(types).contains("supplier.TrustScoreChanged", "supplier.SupplierBanned");

        // redeliveryChangesNothing: a second send of the same event id is a no-op
        publish("compliance.AuditClosed", eventId, id, payload);
        Thread.sleep(3000);
        assertThat(score(id)).isEqualTo(35);
        assertThat(historyRows(id)).isEqualTo(1);
    }

    @Test
    void nonTrustViolationIgnored() throws Exception {
        String id = supplierAt70();
        UUID ignoredId = UUID.randomUUID();
        publish("compliance.RuleViolated", ignoredId, id, ruleViolated(id, "HIGH", false));
        // a later trust-affecting event on the same partition proves the first one was consumed
        publish("compliance.RuleViolated", UUID.randomUUID(), id, ruleViolated(id, "MEDIUM", true));

        await().atMost(Duration.ofSeconds(30)).untilAsserted(() -> assertThat(score(id)).isEqualTo(65));
        assertThat(historyRows(id)).isEqualTo(1);
        assertThat(jdbc.sql("SELECT count(*) FROM trust_score_change WHERE source_event_id = :e")
                .param("e", ignoredId).query(Long.class).single()).isZero();
    }

    @Test
    void auditForUnknownSupplierGoesStraightToTheDeadLetterTopic() {
        UUID eventId = UUID.randomUUID();
        publish("compliance.AuditClosed", eventId, "SUP-999", auditClosed("SUP-999", "PASSED", 0, 0, 0));

        var props = Map.<String, Object>of(
                ConsumerConfig.BOOTSTRAP_SERVERS_CONFIG, kafka.getBootstrapServers(),
                ConsumerConfig.GROUP_ID_CONFIG, "it-" + UUID.randomUUID(),
                ConsumerConfig.AUTO_OFFSET_RESET_CONFIG, "earliest",
                ConsumerConfig.KEY_DESERIALIZER_CLASS_CONFIG, StringDeserializer.class,
                ConsumerConfig.VALUE_DESERIALIZER_CLASS_CONFIG, StringDeserializer.class);
        try (var consumer = new KafkaConsumer<String, String>(props)) {
            consumer.subscribe(List.of(COMPLIANCE_TOPIC + ".supplier-service-dlt"));
            await().atMost(Duration.ofSeconds(30)).until(() -> {
                for (var r : consumer.poll(Duration.ofMillis(500))) {
                    if (r.value().contains(eventId.toString())) {
                        return true;
                    }
                }
                return false;
            });
        }
    }
}
