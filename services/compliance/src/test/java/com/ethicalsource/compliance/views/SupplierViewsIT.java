package com.ethicalsource.compliance.views;

import static org.assertj.core.api.Assertions.assertThat;

import com.ethicalsource.compliance.ComplianceIT;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;
import org.apache.kafka.clients.consumer.ConsumerConfig;
import org.apache.kafka.clients.consumer.KafkaConsumer;
import org.apache.kafka.common.serialization.StringDeserializer;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.ApplicationListener;
import org.springframework.context.PayloadApplicationEvent;
import org.springframework.context.ConfigurableApplicationContext;

class SupplierViewsIT extends ComplianceIT {

    private static final String TOPIC = "supplier.events.v1";
    private static final Instant T0 = Instant.parse("2026-12-12T09:00:00Z");

    @Autowired ViewQueries views;
    @Autowired ConfigurableApplicationContext context;
    @Value("${spring.kafka.bootstrap-servers}") String bootstrap;

    private static void send(String sup, String type, UUID eventId, Instant at, String payload) {
        publish(TOPIC, sup, """
                {"eventId":"%s","type":"%s","version":1,"occurredAt":"%s","producer":"supplier-service",
                 "subject":"%s","payload":%s}""".formatted(eventId, type, at, sup, payload));
    }

    private static void registered(String sup, Instant at) {
        send(sup, "supplier.SupplierRegistered", UUID.randomUUID(), at,
                "{\"supplierId\":\"%s\",\"name\":\"Acme\",\"country\":\"IN\"}".formatted(sup));
    }

    private static void approved(String sup, Instant at) {
        send(sup, "supplier.SupplierApproved", UUID.randomUUID(), at, "{\"supplierId\":\"%s\"}".formatted(sup));
    }

    private static void trust(String sup, UUID eventId, Instant at, int from, int to) {
        send(sup, "supplier.TrustScoreChanged", eventId, at,
                ("{\"supplierId\":\"%s\",\"previousScore\":%d,\"newScore\":%d,\"reason\":\"r\","
                        + "\"cause\":\"CERTIFICATE_EXPIRED\"}").formatted(sup, from, to));
    }

    private static String certificateVerified(UUID cert, String sup) {
        return ("{\"certificateId\":\"%s\",\"supplierId\":\"%s\",\"standard\":\"GOTS\","
                + "\"materials\":[\"COTTON\",\"LINEN\"],\"validFrom\":\"2026-01-01\",\"validTo\":\"2027-01-01\"}")
                .formatted(cert, sup);
    }

    private int processedCount() {
        return jdbc.sql("SELECT count(*) FROM processed_event WHERE consumer = 'compliance-service'")
                .query(Integer.class).single();
    }

    @Test
    void registeredApprovedAndTrustChangeBuildTheView() {
        var sup = "SUP-101";
        registered(sup, T0);
        approved(sup, T0.plusSeconds(1));
        trust(sup, UUID.randomUUID(), T0.plusSeconds(2), 70, 60);

        await().untilAsserted(() -> assertThat(views.supplier(sup)).hasValueSatisfying(v -> {
            assertThat(v.name()).isEqualTo("Acme");
            assertThat(v.status()).isEqualTo("APPROVED");
            assertThat(v.trustScore()).isEqualTo(60);
            assertThat(v.lastEventAt()).isEqualTo(T0.plusSeconds(2));
        }));
    }

    @Test
    void registeredStartsPendingAtSeventy() {
        registered("SUP-102", T0);

        await().untilAsserted(() -> assertThat(views.supplier("SUP-102")).hasValueSatisfying(v -> {
            assertThat(v.status()).isEqualTo("PENDING");
            assertThat(v.trustScore()).isEqualTo(70);
        }));
    }

    @Test
    void outOfOrderKeepsNewer() {
        var sup = "SUP-103";
        registered(sup, T0);
        trust(sup, UUID.randomUUID(), T0.plusSeconds(10), 70, 60);
        trust(sup, UUID.randomUUID(), T0.plusSeconds(5), 70, 65);
        // a later event on the same partition proves the stale one was consumed first
        approved(sup, T0.plusSeconds(11));

        await().untilAsserted(() -> assertThat(views.supplier(sup)).hasValueSatisfying(v ->
                assertThat(v.status()).isEqualTo("APPROVED")));
        assertThat(views.supplier(sup).orElseThrow().trustScore()).isEqualTo(60);
        assertThat(processedCount()).isEqualTo(4);
    }

    @Test
    void sameEventTwiceIsAppliedOnce() {
        var sup = "SUP-104";
        var id = UUID.randomUUID();
        registered(sup, T0);
        trust(sup, id, T0.plusSeconds(1), 70, 60);
        trust(sup, id, T0.plusSeconds(1), 70, 60);
        approved(sup, T0.plusSeconds(2));

        await().untilAsserted(() -> assertThat(views.supplier(sup)).hasValueSatisfying(v ->
                assertThat(v.status()).isEqualTo("APPROVED")));
        assertThat(processedCount()).isEqualTo(3);
        assertThat(views.supplier(sup).orElseThrow().trustScore()).isEqualTo(60);
    }

    @Test
    void bannedAndReinstatedMoveTheStatus() {
        var sup = "SUP-105";
        registered(sup, T0);
        send(sup, "supplier.SupplierBanned", UUID.randomUUID(), T0.plusSeconds(1),
                "{\"supplierId\":\"%s\",\"reason\":\"x\",\"automatic\":true}".formatted(sup));
        await().untilAsserted(() -> assertThat(views.supplier(sup).orElseThrow().status()).isEqualTo("BANNED"));
        send(sup, "supplier.SupplierReinstated", UUID.randomUUID(), T0.plusSeconds(2),
                "{\"supplierId\":\"%s\",\"reason\":\"x\"}".formatted(sup));
        await().untilAsserted(() -> assertThat(views.supplier(sup).orElseThrow().status()).isEqualTo("APPROVED"));
    }

    @Test
    void poisonDoesNotBlock() {
        var sup = "SUP-106";
        publish(TOPIC, sup, "{not json");
        registered(sup, T0);

        await().untilAsserted(() -> assertThat(views.supplier(sup)).isPresent());
        await().until(() -> deadLetterHolds(sup));
    }

    @Test
    void certificateVerifiedThenExpired() {
        var sup = "SUP-107";
        var cert = UUID.randomUUID();
        send(sup, "supplier.CertificateVerified", UUID.randomUUID(), T0, certificateVerified(cert, sup));

        await().untilAsserted(() -> assertThat(jdbc.sql("SELECT status FROM certificate_view").query(String.class).list())
                .containsExactly("VALID"));
        assertThat(views.certificatesExpiringBefore(LocalDate.parse("2027-06-01"))).singleElement().satisfies(c -> {
            assertThat(c.certificateId()).isEqualTo(cert);
            assertThat(c.materials()).containsExactly("COTTON", "LINEN");
            assertThat(c.validTo()).isEqualTo(LocalDate.parse("2027-01-01"));
        });
        assertThat(views.certificatesExpiringBefore(LocalDate.parse("2026-06-01"))).isEmpty();

        send(sup, "supplier.CertificateExpired", UUID.randomUUID(), T0.plusSeconds(1),
                ("{\"certificateId\":\"%s\",\"supplierId\":\"%s\",\"standard\":\"GOTS\",\"validTo\":\"2027-01-01\"}")
                        .formatted(cert, sup));

        await().untilAsserted(() -> assertThat(jdbc.sql("SELECT status FROM certificate_view").query(String.class).list())
                .containsExactly("EXPIRED"));
        assertThat(views.certificatesExpiringBefore(LocalDate.parse("2027-06-01"))).isEmpty();
    }

    @Test
    void sameInstantScoreAndBanApplyInEitherOrder() {
        var at = T0.plusSeconds(1);
        for (var order : List.of("SUP-109", "SUP-110")) {
            registered(order, T0);
            Runnable ban = () -> send(order, "supplier.SupplierBanned", UUID.randomUUID(), at,
                    "{\"supplierId\":\"%s\",\"reason\":\"x\",\"automatic\":true}".formatted(order));
            Runnable score = () -> trust(order, UUID.randomUUID(), at, 70, 35);
            if (order.equals("SUP-109")) {
                score.run();
                ban.run();
            } else {
                ban.run();
                score.run();
            }
        }

        for (var sup : List.of("SUP-109", "SUP-110")) {
            await().untilAsserted(() -> assertThat(views.supplier(sup)).hasValueSatisfying(v -> {
                assertThat(v.status()).isEqualTo("BANNED");
                assertThat(v.trustScore()).isEqualTo(35);
            }));
        }
    }

    @Test
    void approvedBeforeRegisteredKeepsApprovedAndFillsTheName() {
        var sup = "SUP-111";
        approved(sup, T0.plusSeconds(1));
        await().untilAsserted(() -> assertThat(views.supplier(sup)).hasValueSatisfying(v -> {
            assertThat(v.status()).isEqualTo("APPROVED");
            assertThat(v.name()).isNull();
        }));

        registered(sup, T0);

        await().untilAsserted(() -> assertThat(views.supplier(sup)).hasValueSatisfying(v -> {
            assertThat(v.name()).isEqualTo("Acme");
            assertThat(v.status()).isEqualTo("APPROVED");
            assertThat(v.trustScore()).isEqualTo(70);
        }));
    }

    @Test
    void expiredBeforeVerifiedStaysExpired() {
        var sup = "SUP-112";
        var cert = UUID.randomUUID();
        send(sup, "supplier.CertificateExpired", UUID.randomUUID(), T0,
                ("{\"certificateId\":\"%s\",\"supplierId\":\"%s\",\"standard\":\"GOTS\",\"validTo\":\"2027-01-01\"}")
                        .formatted(cert, sup));
        await().untilAsserted(() -> assertThat(jdbc.sql("SELECT status FROM certificate_view").query(String.class).list())
                .containsExactly("EXPIRED"));

        send(sup, "supplier.CertificateVerified", UUID.randomUUID(), T0.plusSeconds(1), certificateVerified(cert, sup));

        await().untilAsserted(() -> assertThat(jdbc.sql("SELECT materials FROM certificate_view")
                .query((rs, n) -> List.of((String[]) rs.getArray(1).getArray())).list())
                .containsExactly(List.of("COTTON", "LINEN")));
        assertThat(jdbc.sql("SELECT status FROM certificate_view").query(String.class).list()).containsExactly("EXPIRED");
    }

    @Test
    void publishesASpringEventForEachNewEventOnly() {
        var sup = "SUP-108";
        var id = UUID.randomUUID();
        var seen = new CopyOnWriteArrayList<SupplierEventReceived>();
        // Plain records reach listeners wrapped in a PayloadApplicationEvent
        ApplicationListener<PayloadApplicationEvent<?>> listener = e -> {
            if (e.getPayload() instanceof SupplierEventReceived received) {
                seen.add(received);
            }
        };
        context.addApplicationListener(listener);
        try {
            send(sup, "supplier.SupplierRegistered", id, T0,
                    "{\"supplierId\":\"%s\",\"name\":\"Acme\",\"country\":\"IN\"}".formatted(sup));
            send(sup, "supplier.SupplierRegistered", id, T0,
                    "{\"supplierId\":\"%s\",\"name\":\"Acme\",\"country\":\"IN\"}".formatted(sup));
            approved(sup, T0.plusSeconds(1));

            await().untilAsserted(() -> assertThat(seen).extracting(e -> e.event().type())
                    .containsExactly("supplier.SupplierRegistered", "supplier.SupplierApproved"));
        } finally {
            context.removeApplicationListener(listener);
        }
    }

    private boolean deadLetterHolds(String key) {
        var props = Map.<String, Object>of(
                ConsumerConfig.BOOTSTRAP_SERVERS_CONFIG, bootstrap,
                ConsumerConfig.GROUP_ID_CONFIG, "it-" + UUID.randomUUID(),
                ConsumerConfig.AUTO_OFFSET_RESET_CONFIG, "earliest",
                ConsumerConfig.KEY_DESERIALIZER_CLASS_CONFIG, StringDeserializer.class,
                ConsumerConfig.VALUE_DESERIALIZER_CLASS_CONFIG, StringDeserializer.class);
        try (var consumer = new KafkaConsumer<String, String>(props)) {
            consumer.subscribe(List.of(TOPIC + ".compliance-service-dlt"));
            for (int i = 0; i < 6; i++) {
                for (var r : consumer.poll(Duration.ofMillis(500))) {
                    if (key.equals(r.key()) && r.value().contains("{not json")) {
                        return true;
                    }
                }
            }
            return false;
        }
    }
}
