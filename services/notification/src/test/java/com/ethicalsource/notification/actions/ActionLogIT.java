package com.ethicalsource.notification.actions;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.nullValue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.ethicalsource.notification.NotificationIT;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Arrays;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.kafka.core.KafkaTemplate;

class ActionLogIT extends NotificationIT {

    private static final String TOPIC = "actions.events.v1";
    private static final String DLT = TOPIC + ".notification-service-dlt";
    private static final String API = "/api/actions";

    @Autowired private KafkaTemplate<Object, Object> template;

    @Test
    void eventDeliveredTwiceIsStoredOnce() throws Exception {
        var id = UUID.randomUUID();
        var key = "twice-" + id;
        var event = action(id, "2026-12-22T09:30:00Z", "actor-1", "supplier.ban", "SUPPLIER", "SUP-001");

        publish(TOPIC, key, event);
        publish(TOPIC, key, event);
        publish(TOPIC, key,
                action(UUID.randomUUID(), "2026-12-22T09:31:00Z", "actor-2", "supplier.ban", "SUPPLIER", "SUP-001"));
        awaitRows(2);
        // a failed redelivery would reach the first retry topic before the dead letter one
        assertThat(keysOn(TOPIC + ".notification-service-retry-0")).doesNotContain(key);
        assertThat(keysOn(DLT)).doesNotContain(key);

        mvc.perform(get(API).with(officer()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.page.totalElements").value(2))
                .andExpect(jsonPath("$.content[1].eventId").value(id.toString()))
                .andExpect(jsonPath("$.content[1].actorId").value("actor-1"))
                .andExpect(jsonPath("$.content[1].actorRoles[0]").value("OFFICER"))
                .andExpect(jsonPath("$.content[1].actorSupplierId").isEmpty())
                .andExpect(jsonPath("$.content[1].action").value("supplier.ban"))
                .andExpect(jsonPath("$.content[1].subjectType").value("SUPPLIER"))
                .andExpect(jsonPath("$.content[1].subjectId").value("SUP-001"))
                .andExpect(jsonPath("$.content[1].occurredAt").value("2026-12-22T09:30:00Z"));
    }

    @Test
    void anEntryComesBackComplete() throws Exception {
        var id = UUID.randomUUID();
        var before = Instant.now().truncatedTo(ChronoUnit.MILLIS);
        publish(TOPIC, "k", envelope(id, "actions.ActionRecorded", "2026-12-22T09:30:00Z", """
                {"actorId":"actor-1","actorRoles":["OFFICER","AUDITOR"],"actorSupplierId":"SUP-007",
                 "action":"audit.close","subjectType":"AUDIT","subjectId":"A-1"}"""));
        awaitRows(1);

        var body = mvc.perform(get(API).with(officer()))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        var entry = json.readTree(body).get("content").get(0);
        assertThat(Instant.parse(entry.get("recordedAt").asString())).isBetween(before, Instant.now());
        var expected = json.readTree("""
                {"eventId":"%s","actorId":"actor-1","actorRoles":["OFFICER","AUDITOR"],"actorSupplierId":"SUP-007",
                 "action":"audit.close","subjectType":"AUDIT","subjectId":"A-1",
                 "occurredAt":"2026-12-22T09:30:00Z","actorName":null,"recordedAt":"%s"}"""
                .formatted(id, entry.get("recordedAt").asString()));
        assertThat(entry).isEqualTo(expected);
    }

    @Test
    void filtersCombineAndNewestComesFirst() throws Exception {
        var at = "2026-12-22T09:00:00Z";
        var low = "00000000-0000-0000-0000-000000000001";
        var high = "00000000-0000-0000-0000-000000000002";
        var newest = "00000000-0000-0000-0000-000000000003";
        publish(TOPIC, "k", action(UUID.fromString(newest), "2026-12-22T10:00:00Z", "actor-2", "audit.close",
                "AUDIT", "A-1"));
        publish(TOPIC, "k", action(UUID.fromString(low), at, "actor-1", "supplier.ban", "SUPPLIER", "SUP-001"));
        publish(TOPIC, "k", action(UUID.fromString(high), at, "actor-1", "supplier.approve", "SUPPLIER", "SUP-002"));
        awaitRows(3);

        expect("", newest, high, low);
        expect("?actorId=actor-1", high, low);
        expect("?action=audit.close", newest);
        expect("?subjectType=SUPPLIER", high, low);
        expect("?subjectId=SUP-001", low);
        expect("?actorId=actor-1&action=supplier.ban&subjectType=SUPPLIER&subjectId=SUP-001", low);
        expect("?actorId=actor-2&subjectType=SUPPLIER");
        expect("?actorId=x'%20OR%20'1'='1");
        mvc.perform(get(API + "?size=1&page=1&subjectType=SUPPLIER").with(officer()))
                .andExpect(jsonPath("$.content[0].eventId").value(low))
                .andExpect(jsonPath("$.page.totalElements").value(2));
        mvc.perform(get(API + "?size=101").with(officer())).andExpect(status().isBadRequest());
    }

    @Test
    void namesThePersonBehindAnEntry() throws Exception {
        publish(TOPIC, "k", action(UUID.randomUUID(), "2026-12-22T09:02:00Z",
                "a2000000-0000-4000-8000-000000000002", "audit.close", "AUDIT", "A-1"));
        publish(TOPIC, "k", action(UUID.randomUUID(), "2026-12-22T09:01:00Z", "system", "audit.close", "AUDIT", "A-2"));
        publish(TOPIC, "k", action(UUID.randomUUID(), "2026-12-22T09:00:00Z", UUID.randomUUID().toString(),
                "audit.close", "AUDIT", "A-3"));
        awaitRows(3);

        mvc.perform(get(API).with(officer()))
                .andExpect(jsonPath("$.content[0].actorName").value("Olivia Officer"))
                .andExpect(jsonPath("$.content[1].actorName").value(nullValue()))
                .andExpect(jsonPath("$.content[2].actorName").value(nullValue()));
    }

    @Test
    void onlyOfficersMayRead() throws Exception {
        mvc.perform(get(API).with(auditor("auditor-1"))).andExpect(status().isForbidden());
        mvc.perform(get(API).with(supplier("SUP-001"))).andExpect(status().isForbidden());
        mvc.perform(get(API).with(service())).andExpect(status().isForbidden());
    }

    @Test
    void badRecordsAreDeadLetteredAndOtherTypesIgnored() {
        var empty = "null-" + UUID.randomUUID();
        var unknown = "unknown-" + UUID.randomUUID();
        var ignored = "ignored-" + UUID.randomUUID();

        template.send(TOPIC, empty, null).join();
        publish(TOPIC, unknown, envelope(UUID.randomUUID(), "actions.Invented", "2026-12-22T09:00:00Z", "{}"));
        publish(TOPIC, ignored, envelope(UUID.randomUUID(), "supplier.SupplierBanned", "2026-12-22T09:00:00Z",
                "{\"supplierId\":\"SUP-001\",\"reason\":\"fraud\",\"automatic\":false}"));
        // same key, so the stored row proves the ignored event was consumed
        publish(TOPIC, ignored,
                action(UUID.randomUUID(), "2026-12-22T09:30:00Z", "actor-1", "supplier.ban", "SUPPLIER", "SUP-001"));

        awaitRows(1);
        await().untilAsserted(() -> assertThat(keysOn(DLT)).contains(empty, unknown));
        assertThat(keysOn(DLT)).doesNotContain(ignored);
    }

    private void expect(String query, String... ids) throws Exception {
        var body = mvc.perform(get(java.net.URI.create(API + query)).with(officer()))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        assertThat(json.readTree(body).get("content").valueStream().map(n -> n.get("eventId").asString()))
                .as(query)
                .containsExactlyElementsOf(Arrays.asList(ids));
    }

    private void awaitRows(long expected) {
        await().untilAsserted(() -> assertThat(jdbc.sql("SELECT count(*) FROM action_log").query(Long.class).single())
                .isEqualTo(expected));
    }

    private static String action(UUID eventId, String at, String actor, String action, String type, String subject) {
        return envelope(eventId, "actions.ActionRecorded", at, """
                {"actorId":"%s","actorRoles":["OFFICER"],"actorSupplierId":null,"action":"%s",
                 "subjectType":"%s","subjectId":"%s"}""".formatted(actor, action, type, subject));
    }

    private static String envelope(UUID eventId, String type, String at, String payload) {
        return """
                {"eventId":"%s","type":"%s","version":1,"occurredAt":"%s","producer":"test",
                 "subject":"SUP-001","payload":%s}""".formatted(eventId, type, at, payload);
    }
}
