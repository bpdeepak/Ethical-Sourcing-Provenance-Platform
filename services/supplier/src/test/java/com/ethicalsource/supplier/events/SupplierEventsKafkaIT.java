package com.ethicalsource.supplier.events;

import static org.assertj.core.api.Assertions.assertThat;

import com.ethicalsource.contracts.ContractSchemas;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import org.apache.kafka.common.header.Header;
import org.junit.jupiter.api.Test;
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
class SupplierEventsKafkaIT extends KafkaOutboxITSupport {

    @Container
    @ServiceConnection
    static PostgreSQLContainer postgres = new PostgreSQLContainer("postgres:18-alpine");

    @Container
    @ServiceConnection
    static KafkaContainer kafka = new KafkaContainer(KAFKA_IMAGE);

    @Test
    void registeredThenApprovedArriveInOrderKeyedBySupplierAndMatchTheContract() throws Exception {
        String id = createSupplier("Kafka Textiles");
        approve(id);

        var records = consume(kafka, id, 2, Duration.ofSeconds(30));

        assertThat(records).hasSize(2);
        assertThat(records).extracting(r -> json.readTree(r.value()).get("type").asString())
                .containsExactly("supplier.SupplierRegistered", "supplier.SupplierApproved");
        for (var record : records) {
            var envelope = json.readTree(record.value());
            assertThat(ContractSchemas.validate(envelope.get("type").asString(), 1, envelope)).isEmpty();
            assertThat(envelope.get("subject").asString()).isEqualTo(id);
            Header header = record.headers().lastHeader("esp-event-type");
            assertThat(new String(header.value(), StandardCharsets.UTF_8)).isEqualTo(envelope.get("type").asString());
        }
    }

    @Test
    void namastackRecordKeyIsTheSupplierId() throws Exception {
        String id = createSupplier("Keyed Textiles");
        approve(id);

        var keys = jdbc.sql("SELECT record_key FROM outbox_record WHERE record_key = :id")
                .param("id", id).query(String.class).list();

        assertThat(keys).hasSize(2).containsOnly(id);
    }
}
