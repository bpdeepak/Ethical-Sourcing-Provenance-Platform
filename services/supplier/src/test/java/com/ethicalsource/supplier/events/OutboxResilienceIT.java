package com.ethicalsource.supplier.events;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;
import org.awaitility.Awaitility;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.testcontainers.DockerClientFactory;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.kafka.KafkaContainer;
import org.testcontainers.postgresql.PostgreSQLContainer;

@SpringBootTest(properties = {
        "esp.security.issuer=http://localhost:8180/realms/esp",
        "esp.security.jwk-set-uri=http://localhost:1/certs",
        "ESP_OTEL_ENABLED=false",
        "spring.kafka.producer.properties.delivery.timeout.ms=3000",
        "spring.kafka.producer.properties.request.timeout.ms=1000",
        "spring.kafka.producer.properties.max.block.ms=1000",
        "namastack.outbox.enabled=true",
        "namastack.outbox.retry.exponential.initial-delay=500ms",
        "namastack.outbox.retry.exponential.max-delay=2s"})
@AutoConfigureMockMvc
@Testcontainers
class OutboxResilienceIT extends KafkaOutboxITSupport {

    @Container
    @ServiceConnection
    static PostgreSQLContainer postgres = new PostgreSQLContainer("postgres:18-alpine");

    @Container
    @ServiceConnection
    static KafkaContainer kafka = new KafkaContainer(KAFKA_IMAGE);

    @Test
    void eventsCommittedWhileKafkaIsDownAreDeliveredInOrderAfterItRecovers() throws Exception {
        var docker = DockerClientFactory.instance().client();
        docker.pauseContainerCmd(kafka.getContainerId()).exec();
        String id;
        try {
            id = createSupplier("Resilient Textiles");
            approve(id);

            // more failed attempts than Namastack's default max-retries (3) proves the shipped limit is higher
            Awaitility.await().atMost(Duration.ofSeconds(20)).untilAsserted(() ->
                    assertThat(maxFailureCount(id)).isGreaterThan(3));
            var rows = jdbc.sql("SELECT status, completed_at FROM outbox_record WHERE record_key = :id")
                    .param("id", id).query().listOfRows();
            assertThat(rows).hasSize(2).allSatisfy(row -> {
                assertThat(row.get("status")).isNotEqualTo("FAILED");
                assertThat(row.get("completed_at")).isNull();
            });
        } finally {
            docker.unpauseContainerCmd(kafka.getContainerId()).exec();
        }

        var records = consume(kafka, id, 2, Duration.ofSeconds(30));

        assertThat(records).extracting(r -> json.readTree(r.value()).get("type").asString())
                .containsExactly("supplier.SupplierRegistered", "supplier.SupplierApproved");
        Awaitility.await().atMost(Duration.ofSeconds(30)).untilAsserted(() ->
                assertThat(jdbc.sql("SELECT count(*) FROM outbox_record WHERE record_key = :id AND completed_at IS NOT NULL")
                        .param("id", id).query(Long.class).single()).isEqualTo(2L));
    }

    private int maxFailureCount(String id) {
        return jdbc.sql("SELECT coalesce(max(failure_count), 0) FROM outbox_record WHERE record_key = :id")
                .param("id", id).query(Integer.class).single();
    }
}
