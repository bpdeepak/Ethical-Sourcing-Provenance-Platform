package com.ethicalsource.compliance.rules;

import static org.assertj.core.api.Assertions.assertThat;

import com.ethicalsource.compliance.ComplianceIT;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.apache.kafka.clients.consumer.ConsumerConfig;
import org.apache.kafka.clients.consumer.KafkaConsumer;
import org.apache.kafka.common.serialization.StringDeserializer;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Value;
import tools.jackson.databind.JsonNode;

class RuleEvaluationIT extends ComplianceIT {

    private static final Instant T0 = Instant.parse("2026-12-12T09:00:00Z");

    @Value("${spring.kafka.bootstrap-servers}") String bootstrap;

    private static void ledger(String sup, UUID eventId, String in, String out) {
        publish("provenance.events.v1", sup, """
                {"eventId":"%s","type":"provenance.LedgerEventRecorded","version":1,"occurredAt":"%s",
                 "producer":"provenance-service","subject":"%s","payload":{"eventId":"%s","ledgerType":"TRANSFORM",
                 "actorSupplierId":"%s","siteId":"9a8b7c6d-5e4f-4a3b-8c2d-1e0f9a8b7c6d","assets":[
                 {"id":"11111111-1111-4111-8111-111111111111","role":"INPUT","material":"COTTON","quantity":"%s","unit":"kg"},
                 {"id":"33333333-3333-4333-8333-333333333333","role":"OUTPUT","material":"YARN","quantity":"%s","unit":"kg"}],
                 "hash":"a3f1c2d4e5b60718293a4b5c6d7e8f90a1b2c3d4e5f60718293a4b5c6d7e8f90","prevHashes":[]}}"""
                .formatted(eventId, T0, sup, eventId, sup, in, out));
    }

    private static void supplierEvent(String sup, String type, UUID eventId, String payload) {
        publish("supplier.events.v1", sup, """
                {"eventId":"%s","type":"%s","version":1,"occurredAt":"%s","producer":"supplier-service",
                 "subject":"%s","payload":%s}""".formatted(eventId, type, T0, sup, payload));
    }

    private static void trust(String sup, UUID eventId, int from, int to) {
        supplierEvent(sup, "supplier.TrustScoreChanged", eventId,
                ("{\"supplierId\":\"%s\",\"previousScore\":%d,\"newScore\":%d,\"reason\":\"r\","
                        + "\"cause\":\"CERTIFICATE_EXPIRED\"}").formatted(sup, from, to));
    }

    private int count(String table, String sup) {
        return jdbc.sql("SELECT count(*) FROM " + table + " WHERE supplier_id = :s").param("s", sup)
                .query(Integer.class).single();
    }

    private void awaitProcessed(String consumer, UUID eventId) {
        await().untilAsserted(() -> assertThat(jdbc.sql(
                "SELECT count(*) FROM processed_event WHERE consumer = :c AND event_id = :e")
                .param("c", consumer).param("e", eventId).query(Integer.class).single()).isEqualTo(1));
    }

    /** Records on compliance.events.v1 for one supplier: the type header paired with the parsed envelope. */
    private List<Map.Entry<String, JsonNode>> published(String sup, int atLeast) {
        var props = Map.<String, Object>of(
                ConsumerConfig.BOOTSTRAP_SERVERS_CONFIG, bootstrap,
                ConsumerConfig.GROUP_ID_CONFIG, "test-" + UUID.randomUUID(),
                ConsumerConfig.AUTO_OFFSET_RESET_CONFIG, "earliest",
                ConsumerConfig.KEY_DESERIALIZER_CLASS_CONFIG, StringDeserializer.class,
                ConsumerConfig.VALUE_DESERIALIZER_CLASS_CONFIG, StringDeserializer.class);
        var out = new ArrayList<Map.Entry<String, JsonNode>>();
        try (var consumer = new KafkaConsumer<String, String>(props)) {
            consumer.subscribe(List.of("compliance.events.v1"));
            var deadline = System.nanoTime() + Duration.ofSeconds(20).toNanos();
            while (out.size() < atLeast && System.nanoTime() < deadline) {
                for (var r : consumer.poll(Duration.ofMillis(300))) {
                    if (sup.equals(r.key())) {
                        var type = new String(r.headers().lastHeader("esp-event-type").value(), StandardCharsets.UTF_8);
                        out.add(Map.entry(type, json.readTree(r.value())));
                    }
                }
            }
        }
        return out;
    }

    private static JsonNode ofType(List<Map.Entry<String, JsonNode>> events, String suffix) {
        return events.stream().filter(e -> e.getKey().endsWith(suffix)).findFirst().orElseThrow().getValue();
    }

    @Test
    void yieldViolationRaisesAnAlertAndPublishesBothEvents() {
        var sup = "SUP-201";
        var eventId = UUID.randomUUID();
        ledger(sup, eventId, "100", "120");

        await().untilAsserted(() -> assertThat(count("alert", sup)).isEqualTo(1));
        assertThat(count("rule_violation", sup)).isEqualTo(1);
        assertThat(jdbc.sql("SELECT status FROM alert WHERE supplier_id = :s").param("s", sup)
                .query(String.class).single()).isEqualTo("OPEN");
        assertThat(jdbc.sql("SELECT count(*) FROM rule_violation v JOIN alert a ON a.id = v.alert_id WHERE v.supplier_id = :s")
                .param("s", sup).query(Integer.class).single()).isEqualTo(1);

        var events = published(sup, 2);
        assertThat(events).extracting(Map.Entry::getKey)
                .containsExactlyInAnyOrder("compliance.RuleViolated", "compliance.AlertRaised");
        var violated = ofType(events, "RuleViolated");
        assertThat(violated.get("subject").asString()).isEqualTo(sup);
        assertThat(violated.get("payload").get("affectsTrust").asBoolean()).isTrue();
        assertThat(violated.get("payload").get("sourceEventId").asString()).isEqualTo(eventId.toString());
        var output = "33333333-3333-4333-8333-333333333333";
        assertThat(violated.get("payload").get("evidence").get("outputAssetIds").values())
                .extracting(n -> n.asString()).containsExactly(output);
        assertThat(jdbc.sql("SELECT evidence -> 'outputAssetIds' ->> 0 FROM rule_violation WHERE supplier_id = :s")
                .param("s", sup).query(String.class).single()).isEqualTo(output);
        assertThat(ofType(events, "AlertRaised").get("payload").get("title").asString())
                .isEqualTo("Output exceeds expected yield on YARN transform");
    }

    // the demo seed weaves 900 kg of yarn into 2000 m
    @Test
    void demoWeaveRaisesNoViolation() {
        var sup = "SUP-209";
        var eventId = UUID.randomUUID();
        publish("provenance.events.v1", sup, """
                {"eventId":"%s","type":"provenance.LedgerEventRecorded","version":1,"occurredAt":"%s",
                 "producer":"provenance-service","subject":"%s","payload":{"eventId":"%s","ledgerType":"TRANSFORM",
                 "actorSupplierId":"%s","siteId":"9a8b7c6d-5e4f-4a3b-8c2d-1e0f9a8b7c6d","assets":[
                 {"id":"11111111-1111-4111-8111-111111111111","role":"INPUT","material":"YARN","quantity":"900","unit":"kg"},
                 {"id":"33333333-3333-4333-8333-333333333333","role":"OUTPUT","material":"FABRIC","quantity":"2000","unit":"m"}],
                 "hash":"a3f1c2d4e5b60718293a4b5c6d7e8f90a1b2c3d4e5f60718293a4b5c6d7e8f90","prevHashes":[]}}"""
                .formatted(eventId, T0, sup, eventId, sup));

        awaitProcessed("provenance-events", eventId);

        assertThat(count("rule_violation", sup)).isZero();
    }

    @Test
    void redeliveryChangesNothing() {
        var sup = "SUP-202";
        var eventId = UUID.randomUUID();
        ledger(sup, eventId, "100", "120");
        ledger(sup, eventId, "100", "120");
        var marker = UUID.randomUUID();
        ledger(sup, marker, "100", "90");

        awaitProcessed("provenance-events", marker);

        assertThat(count("rule_violation", sup)).isEqualTo(1);
        assertThat(count("alert", sup)).isEqualTo(1);
    }

    @Test
    void trustRulesNeverAffectTrust() {
        var sup = "SUP-203";
        trust(sup, UUID.randomUUID(), 55, 35);

        await().untilAsserted(() -> assertThat(count("alert", sup)).isEqualTo(1));
        assertThat(jdbc.sql("SELECT affects_trust FROM rule_violation WHERE supplier_id = :s").param("s", sup)
                .query(Boolean.class).single()).isFalse();
        var violated = ofType(published(sup, 2), "RuleViolated");
        assertThat(violated.get("payload").get("ruleType").asString()).isEqualTo("TRUST_SCORE_BELOW");
        assertThat(violated.get("payload").get("affectsTrust").asBoolean()).isFalse();
    }

    @Test
    void secondCrossingWhileOpenLinksToTheSameAlert() {
        var sup = "SUP-204";
        trust(sup, UUID.randomUUID(), 55, 35);
        await().untilAsserted(() -> assertThat(count("alert", sup)).isEqualTo(1));
        trust(sup, UUID.randomUUID(), 60, 40);

        await().untilAsserted(() -> assertThat(count("rule_violation", sup)).isEqualTo(2));
        assertThat(count("alert", sup)).isEqualTo(1);
        assertThat(jdbc.sql("SELECT count(DISTINCT alert_id) FROM rule_violation WHERE supplier_id = :s")
                .param("s", sup).query(Integer.class).single()).isEqualTo(1);
        // 2 RuleViolated + 1 AlertRaised; a second AlertRaised would be the 4th record
        var events = published(sup, 4);
        assertThat(events).hasSize(3);
        assertThat(events.stream().filter(e -> e.getKey().endsWith("AlertRaised")).count()).isEqualTo(1);
    }

    @Test
    void banRaisesASupplierBannedAlertNamedAfterTheSupplier() {
        var sup = "SUP-205";
        supplierEvent(sup, "supplier.SupplierRegistered", UUID.randomUUID(),
                "{\"supplierId\":\"%s\",\"name\":\"Acme\",\"country\":\"IN\"}".formatted(sup));
        supplierEvent(sup, "supplier.SupplierBanned", UUID.randomUUID(),
                "{\"supplierId\":\"%s\",\"reason\":\"Trust score below 40\",\"automatic\":true}".formatted(sup));

        await().untilAsserted(() -> assertThat(jdbc.sql(
                "SELECT title FROM alert WHERE supplier_id = :s AND rule_id = :r")
                .param("s", sup).param("r", BANNED_RULE).query(String.class).optional())
                .hasValue("Acme was banned"));
    }

    @Test
    void aDisabledRuleNeverFires() {
        jdbc.sql("UPDATE rule SET enabled = false WHERE id = :id").param("id", YIELD_RULE).update();
        var sup = "SUP-206";
        var eventId = UUID.randomUUID();
        ledger(sup, eventId, "100", "120");

        awaitProcessed("provenance-events", eventId);

        assertThat(count("rule_violation", sup)).isZero();
        assertThat(count("alert", sup)).isZero();
    }
}
