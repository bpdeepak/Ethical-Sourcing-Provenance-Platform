package com.ethicalsource.supplier;

import java.time.Duration;
import org.awaitility.Awaitility;
import org.junit.jupiter.api.BeforeEach;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.testcontainers.postgresql.PostgreSQLContainer;

/** Base for supplier ITs: one Postgres and one Spring context shared by every subclass. */
@SpringBootTest(properties = {
        "esp.security.issuer=http://localhost:8180/realms/esp",
        "esp.security.jwk-set-uri=http://localhost:1/certs",
        "ESP_OTEL_ENABLED=false"})
@AutoConfigureMockMvc
public abstract class SupplierIT extends SupplierTestSupport {

    @ServiceConnection
    static final PostgreSQLContainer POSTGRES = new PostgreSQLContainer("postgres:18-alpine");

    static {
        POSTGRES.start();
    }

    // supplier_code_seq is not restarted: unique ids keep late async events and shared Kafka keys apart.
    // Trust listeners run async and would deadlock with TRUNCATE, so let them finish first.
    @BeforeEach
    void resetState() {
        Awaitility.await().atMost(Duration.ofSeconds(30)).until(() -> jdbc.sql(
                        "SELECT count(*) FROM event_publication WHERE completion_date IS NULL AND status <> 'FAILED'")
                .query(Long.class).single() == 0);
        jdbc.sql("TRUNCATE supplier, site, certificate, trust_score_change, event_publication, outbox_record")
                .update();
    }
}
