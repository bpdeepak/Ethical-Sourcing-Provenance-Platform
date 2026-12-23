package com.ethicalsource.notification;

import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Properties;
import java.util.UUID;
import com.ethicalsource.notification.directory.RecipientDirectory;
import org.apache.kafka.clients.consumer.ConsumerConfig;
import org.apache.kafka.clients.consumer.KafkaConsumer;
import org.apache.kafka.clients.producer.KafkaProducer;
import org.apache.kafka.clients.producer.ProducerConfig;
import org.apache.kafka.clients.producer.ProducerRecord;
import org.apache.kafka.common.serialization.StringDeserializer;
import org.apache.kafka.common.serialization.StringSerializer;
import org.awaitility.Awaitility;
import org.awaitility.core.ConditionFactory;
import org.junit.jupiter.api.BeforeEach;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.mail.javamail.JavaMailSenderImpl;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.RequestPostProcessor;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.containers.wait.strategy.Wait;
import org.testcontainers.kafka.KafkaContainer;
import org.testcontainers.lifecycle.Startables;
import org.testcontainers.postgresql.PostgreSQLContainer;
import org.testcontainers.utility.MountableFile;
import tools.jackson.databind.ObjectMapper;

/** Base for notification ITs: one Postgres, Kafka, Keycloak, Mailpit and Spring context shared by every subclass. */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = {
        "esp.security.issuer=" + TestTokens.ISSUER,
        "esp.stream.heartbeat=200ms",
        // Tests run the email worker themselves
        "esp.email.poll-interval=1h",
        "NOTIFICATION_CLIENT_SECRET=test-secret",
        "ESP_OTEL_ENABLED=false"})
@AutoConfigureMockMvc
public abstract class NotificationIT {

    static final PostgreSQLContainer POSTGRES = new PostgreSQLContainer("postgres:18-alpine");
    static final KafkaContainer KAFKA = new KafkaContainer("apache/kafka:4.4.0");
    static final GenericContainer<?> KEYCLOAK = keycloak();
    // Same tag as deploy/compose/compose.infra.yaml
    static final GenericContainer<?> MAILPIT = new GenericContainer<>("axllent/mailpit:v1.35")
            .withExposedPorts(1025, 8025)
            .waitingFor(Wait.forHttp("/readyz").forPort(8025));
    private static final HttpClient HTTP = HttpClient.newHttpClient();
    private static final KafkaProducer<String, String> PRODUCER;

    static {
        Startables.deepStart(POSTGRES, KAFKA, KEYCLOAK, MAILPIT).join();
        var props = new Properties();
        props.put(ProducerConfig.BOOTSTRAP_SERVERS_CONFIG, KAFKA.getBootstrapServers());
        props.put(ProducerConfig.KEY_SERIALIZER_CLASS_CONFIG, StringSerializer.class.getName());
        props.put(ProducerConfig.VALUE_SERIALIZER_CLASS_CONFIG, StringSerializer.class.getName());
        PRODUCER = new KafkaProducer<>(props);
        Runtime.getRuntime().addShutdownHook(new Thread(PRODUCER::close));
    }

    @DynamicPropertySource
    static void properties(DynamicPropertyRegistry registry) {
        registry.add("esp.security.jwk-set-uri", TestTokens::jwkSetUri);
        registry.add("spring.datasource.url", POSTGRES::getJdbcUrl);
        registry.add("spring.datasource.username", POSTGRES::getUsername);
        registry.add("spring.datasource.password", POSTGRES::getPassword);
        registry.add("spring.kafka.bootstrap-servers", KAFKA::getBootstrapServers);
        registry.add("spring.mail.host", MAILPIT::getHost);
        registry.add("spring.mail.port", () -> MAILPIT.getMappedPort(1025));
        registry.add("esp.keycloak.admin-url", NotificationIT::keycloakUrl);
        registry.add("ESP_SECURITY_TOKEN_URI", () -> keycloakUrl() + "/realms/esp/protocol/openid-connect/token");
    }

    @Autowired protected MockMvc mvc;
    @Autowired protected ObjectMapper json;
    @Autowired protected JdbcClient jdbc;
    // Spies live here so every subclass keeps the one context; Mockito resets them after each test
    @MockitoSpyBean protected JavaMailSenderImpl mailSender;
    @MockitoSpyBean protected RecipientDirectory recipients;

    @BeforeEach
    void resetState() throws IOException, InterruptedException {
        // One statement string is one transaction, so the triggers cannot be left disabled
        jdbc.sql("""
                ALTER TABLE action_log DISABLE TRIGGER USER;
                TRUNCATE notification, notification_read, preference, email_job, email_sent, action_log;
                ALTER TABLE action_log ENABLE TRIGGER USER""").update();
        var deleted = HTTP.send(HttpRequest.newBuilder(URI.create("http://%s:%d/api/v1/messages"
                        .formatted(MAILPIT.getHost(), MAILPIT.getMappedPort(8025)))).DELETE().build(),
                HttpResponse.BodyHandlers.discarding());
        if (deleted.statusCode() != 200) {
            throw new IllegalStateException("Could not empty Mailpit: HTTP " + deleted.statusCode());
        }
    }

    protected static String keycloakUrl() {
        return "http://%s:%d".formatted(KEYCLOAK.getHost(), KEYCLOAK.getMappedPort(8080));
    }

    /** Messages Mailpit has received since the test began. */
    protected List<Mail> mailbox() {
        try {
            var response = HTTP.send(HttpRequest.newBuilder(URI.create("http://%s:%d/api/v1/messages?limit=100"
                    .formatted(MAILPIT.getHost(), MAILPIT.getMappedPort(8025)))).build(),
                    HttpResponse.BodyHandlers.ofString());
            var mails = new ArrayList<Mail>();
            for (var message : json.readTree(response.body()).get("messages")) {
                mails.add(new Mail(message.get("To").get(0).get("Address").asString(),
                        message.get("Subject").asString()));
            }
            return mails;
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("Interrupted while reading Mailpit", e);
        }
    }

    public record Mail(String to, String subject) {}

    protected static RequestPostProcessor officer() {
        return token("officer", "user-1", null);
    }

    protected static RequestPostProcessor auditor(String sub) {
        return token("auditor", sub, null);
    }

    protected static RequestPostProcessor officerAndAuditor(String sub) {
        return jwt().jwt(j -> j.subject(sub).claim("realm_access", Map.of("roles", List.of("officer", "auditor"))));
    }

    protected static RequestPostProcessor service() {
        return token("service", "service-account", null);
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

    /** Keys of everything on a topic, read by a throwaway group. */
    protected static List<String> keysOn(String topic) {
        var props = Map.<String, Object>of(
                ConsumerConfig.BOOTSTRAP_SERVERS_CONFIG, KAFKA.getBootstrapServers(),
                ConsumerConfig.GROUP_ID_CONFIG, "it-" + UUID.randomUUID(),
                ConsumerConfig.AUTO_OFFSET_RESET_CONFIG, "earliest");
        var keys = new ArrayList<String>();
        try (var consumer = new KafkaConsumer<>(props, new StringDeserializer(), new StringDeserializer())) {
            consumer.subscribe(List.of(topic));
            for (int i = 0; i < 6; i++) {
                consumer.poll(Duration.ofMillis(500)).forEach(r -> keys.add(r.key()));
            }
        }
        return keys;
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
