package com.ethicalsource.compliance;

import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;

import com.github.tomakehurst.wiremock.WireMockServer;
import com.github.tomakehurst.wiremock.core.WireMockConfiguration;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.Properties;
import java.util.UUID;
import org.apache.kafka.clients.producer.KafkaProducer;
import org.apache.kafka.clients.producer.ProducerConfig;
import org.apache.kafka.clients.producer.ProducerRecord;
import org.apache.kafka.common.serialization.StringSerializer;
import org.awaitility.Awaitility;
import org.awaitility.core.ConditionFactory;
import org.junit.jupiter.api.BeforeEach;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.RequestPostProcessor;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.containers.wait.strategy.Wait;
import org.testcontainers.kafka.KafkaContainer;
import org.testcontainers.postgresql.PostgreSQLContainer;
import org.testcontainers.utility.MountableFile;
import tools.jackson.databind.ObjectMapper;

/** Base for compliance ITs: one Postgres, Kafka, Keycloak, WireMock and Spring context shared by every subclass. */
@SpringBootTest(properties = {
        "esp.security.issuer=http://localhost:8180/realms/esp",
        "esp.security.jwk-set-uri=http://localhost:1/certs",
        "ESP_OTEL_ENABLED=false"})
@AutoConfigureMockMvc
public abstract class ComplianceIT {

    /** Ids of the rules seeded by V3; the per-test cleanup keeps these rows. */
    protected static final UUID YIELD_RULE = UUID.fromString("a1000000-0000-4000-8000-000000000001");
    protected static final UUID TRUST_RULE = UUID.fromString("a1000000-0000-4000-8000-000000000002");
    protected static final UUID BANNED_RULE = UUID.fromString("a1000000-0000-4000-8000-000000000003");
    protected static final UUID EXPIRY_RULE = UUID.fromString("a1000000-0000-4000-8000-000000000004");

    static final PostgreSQLContainer POSTGRES = new PostgreSQLContainer("postgres:18-alpine");
    static final KafkaContainer KAFKA = new KafkaContainer("apache/kafka:4.4.0");
    static final GenericContainer<?> KEYCLOAK = keycloak();
    protected static final WireMockServer WIREMOCK = new WireMockServer(WireMockConfiguration.options().dynamicPort());
    private static final KafkaProducer<String, String> PRODUCER;

    static {
        POSTGRES.start();
        KAFKA.start();
        KEYCLOAK.start();
        WIREMOCK.start();
        var props = new Properties();
        props.put(ProducerConfig.BOOTSTRAP_SERVERS_CONFIG, KAFKA.getBootstrapServers());
        props.put(ProducerConfig.KEY_SERIALIZER_CLASS_CONFIG, StringSerializer.class.getName());
        props.put(ProducerConfig.VALUE_SERIALIZER_CLASS_CONFIG, StringSerializer.class.getName());
        PRODUCER = new KafkaProducer<>(props);
        Runtime.getRuntime().addShutdownHook(new Thread(PRODUCER::close));
    }

    @DynamicPropertySource
    static void properties(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", POSTGRES::getJdbcUrl);
        registry.add("spring.datasource.username", POSTGRES::getUsername);
        registry.add("spring.datasource.password", POSTGRES::getPassword);
        registry.add("spring.kafka.bootstrap-servers", KAFKA::getBootstrapServers);
        registry.add("esp.keycloak.admin-url", ComplianceIT::keycloakUrl);
        registry.add("spring.security.oauth2.client.provider.esp.token-uri",
                () -> keycloakUrl() + "/realms/esp/protocol/openid-connect/token");
        registry.add("spring.security.oauth2.client.registration.esp-compliance.client-secret", () -> "test-secret");
    }

    @Autowired protected MockMvc mvc;
    @Autowired protected ObjectMapper json;
    @Autowired protected JdbcClient jdbc;

    /** Removes everything tests create but keeps the V3 rule seed and the yield references. */
    @BeforeEach
    void resetState() {
        WIREMOCK.resetAll();
        jdbc.sql("""
                TRUNCATE alert, rule_violation, finding, audit, supplier_view, certificate_view,
                         processed_event, event_publication, outbox_record""").update();
        jdbc.sql("DELETE FROM rule WHERE id NOT IN (:a, :b, :c, :d)")
                .param("a", YIELD_RULE).param("b", TRUST_RULE).param("c", BANNED_RULE).param("d", EXPIRY_RULE)
                .update();
        jdbc.sql("""
                UPDATE rule SET enabled = true, version = 0, params = CASE id
                    WHEN :a THEN '{"tolerancePercent": 5}'::jsonb
                    WHEN :b THEN '{"threshold": 50}'::jsonb
                    WHEN :d THEN '{"withinDays": 30}'::jsonb
                    ELSE '{}'::jsonb END""")
                .param("a", YIELD_RULE).param("b", TRUST_RULE).param("d", EXPIRY_RULE).update();
    }

    protected static RequestPostProcessor officer() {
        return token("officer", "user-1", null);
    }

    protected static RequestPostProcessor auditor(String sub) {
        return token("auditor", sub, null);
    }

    protected static RequestPostProcessor officerAndAuditor(String sub) {
        return jwt().jwt(j -> j.subject(sub).claim("realm_access", Map.of("roles", List.of("officer", "auditor"))));
    }

    protected static RequestPostProcessor supplier(String supplierId) {
        return token("supplier", "user-1", supplierId);
    }

    /** Sends one record with a String key and String value on the shared producer, waiting for the ack. */
    protected static void publish(String topic, String key, String value) {
        try {
            PRODUCER.send(new ProducerRecord<>(topic, key, value)).get();
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("Interrupted while publishing to " + topic, e);
        } catch (java.util.concurrent.ExecutionException e) {
            throw new IllegalStateException("Could not publish to " + topic, e);
        }
    }

    protected static ConditionFactory await() {
        return Awaitility.await().atMost(Duration.ofSeconds(20)).pollInterval(Duration.ofMillis(100));
    }

    private static RequestPostProcessor token(String role, String sub, String supplierId) {
        return jwt().jwt(j -> {
            j.subject(sub).claim("realm_access", Map.of("roles", List.of(role)));
            if (supplierId != null) {
                j.claim("supplier_id", supplierId);
            }
        });
    }

    private static String keycloakUrl() {
        return "http://%s:%d".formatted(KEYCLOAK.getHost(), KEYCLOAK.getMappedPort(8080));
    }

    private static GenericContainer<?> keycloak() {
        var realm = Path.of("../../deploy/keycloak/realm-esp.json").toAbsolutePath().normalize();
        if (!Files.isRegularFile(realm)) {
            throw new IllegalStateException("Realm file not found: " + realm);
        }
        return new GenericContainer<>("quay.io/keycloak/keycloak:26.8.2")
                .withCopyFileToContainer(MountableFile.forHostPath(realm), "/opt/keycloak/data/import/realm-esp.json")
                // Every ${...} secret the realm file references
                .withEnv("PROVENANCE_CLIENT_SECRET", "test-secret")
                .withEnv("COMPLIANCE_CLIENT_SECRET", "test-secret")
                .withEnv("NOTIFICATION_CLIENT_SECRET", "test-secret")
                .withEnv("KC_BOOTSTRAP_ADMIN_USERNAME", "admin")
                .withEnv("KC_BOOTSTRAP_ADMIN_PASSWORD", "admin")
                .withCommand("start-dev", "--import-realm")
                .withExposedPorts(8080)
                .waitingFor(Wait.forHttp("/realms/esp/.well-known/openid-configuration").forPort(8080)
                        .withStartupTimeout(Duration.ofMinutes(3)));
    }
}
