package com.ethicalsource.supplier.events;

import static org.assertj.core.api.Assertions.assertThat;

import com.ethicalsource.contracts.ContractSchemas;
import com.ethicalsource.supplier.SupplierOutboxIT;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import org.apache.kafka.common.header.Header;
import org.junit.jupiter.api.Test;

class SupplierEventsKafkaIT extends SupplierOutboxIT {

    @Test
    void registeredThenApprovedArriveInOrderKeyedBySupplierAndMatchTheContract() throws Exception {
        String id = createSupplier("Kafka Textiles");
        approve(id);

        var records = KafkaOutboxITSupport.consume(KAFKA, id, 2, Duration.ofSeconds(30));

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

        var types = jdbc.sql("SELECT record_type FROM outbox_record WHERE record_key = :id")
                .param("id", id).query(String.class).list();

        assertThat(types).map(type -> type.substring(type.lastIndexOf('.') + 1))
                .containsExactlyInAnyOrder("SupplierRegistered", "SupplierApproved", "ActionRecorded",
                        "ActionRecorded");
    }
}
