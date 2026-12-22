package com.ethicalsource.supplier;

import com.ethicalsource.supplier.events.KafkaOutboxITSupport;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.testcontainers.kafka.KafkaContainer;

/** Base for ITs with the outbox on: a second shared context, with Kafka. */
@SpringBootTest(properties = {
        "esp.security.issuer=http://localhost:8180/realms/esp",
        "esp.security.jwk-set-uri=http://localhost:1/certs",
        "namastack.outbox.enabled=true",
        "ESP_OTEL_ENABLED=false"})
public abstract class SupplierOutboxIT extends SupplierIT {

    @ServiceConnection
    protected static final KafkaContainer KAFKA = new KafkaContainer(KafkaOutboxITSupport.KAFKA_IMAGE);

    static {
        KAFKA.start();
    }
}
