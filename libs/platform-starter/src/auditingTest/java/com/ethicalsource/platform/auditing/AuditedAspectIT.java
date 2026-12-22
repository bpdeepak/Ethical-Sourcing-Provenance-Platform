package com.ethicalsource.platform.auditing;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.ethicalsource.contracts.ContractSchemas;
import com.ethicalsource.contracts.EventEnvelope;
import com.ethicalsource.contracts.EventTypes;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.autoconfigure.EnableAutoConfiguration;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.event.EventListener;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;
import org.testcontainers.postgresql.PostgreSQLContainer;
import tools.jackson.databind.json.JsonMapper;

@SpringBootTest(classes = AuditedAspectIT.App.class, webEnvironment = SpringBootTest.WebEnvironment.NONE,
        properties = "ESP_OTEL_ENABLED=false")
class AuditedAspectIT {

    static final PostgreSQLContainer POSTGRES = new PostgreSQLContainer("postgres:18-alpine");

    static {
        POSTGRES.start();
    }

    @DynamicPropertySource
    static void properties(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", POSTGRES::getJdbcUrl);
        registry.add("spring.datasource.username", POSTGRES::getUsername);
        registry.add("spring.datasource.password", POSTGRES::getPassword);
    }

    @Autowired Things things;
    @Autowired Outbox outbox;
    @Autowired JdbcClient jdbc;
    @Autowired PlatformTransactionManager transactions;

    @BeforeEach
    void reset() {
        jdbc.sql("DROP TABLE IF EXISTS thing, outbox").update();
        jdbc.sql("CREATE TABLE thing (id text PRIMARY KEY)").update();
        jdbc.sql("CREATE TABLE outbox (id text NOT NULL)").update();
        outbox.events.clear();
        outbox.failure = null;
    }

    @AfterEach
    void signOut() {
        SecurityContextHolder.clearContext();
    }

    @Test
    void successStoresTheRowAndPublishesOneEvent() {
        signIn("officer-1", List.of("supplier", "officer"), "SUP-001");

        assertThat(things.save("T-1")).isEqualTo("saved T-1");

        assertThat(rows("thing")).containsExactly("T-1");
        assertThat(rows("outbox")).containsExactly("T-1");
        assertThat(outbox.events).singleElement().satisfies(e -> {
            assertThat(e.eventId()).isNotNull();
            assertThat(e.occurredAt()).isNotNull();
            assertThat(e.payload()).isEqualTo(Map.of(
                    "actorId", "officer-1", "actorRoles", List.of("OFFICER", "SUPPLIER"),
                    "actorSupplierId", "SUP-001", "action", "thing.save",
                    "subjectType", "THING", "subjectId", "T-1"));
        });
    }

    @Test
    void subjectCanComeFromTheResult() {
        things.create("T-2");

        assertThat(outbox.events).singleElement()
                .extracting(ActionRecorded::subjectId).isEqualTo("created T-2");
    }

    @Test
    void withoutASignedInUserTheActorIsSystem() {
        things.save("T-1");

        assertThat(outbox.events).singleElement().satisfies(e -> {
            assertThat(e.actorId()).isEqualTo("system");
            assertThat(e.actorRoles()).isEmpty();
            assertThat(e.actorSupplierId()).isNull();
        });
    }

    @Test
    void payloadMatchesTheContract() {
        things.save("T-1");

        var event = outbox.events.getFirst();
        var envelope = new EventEnvelope<>(event.eventId(), EventTypes.ACTION_RECORDED, 1, event.occurredAt(), null,
                "test", event.subjectId(), event.payload());
        assertThat(ContractSchemas.validate(EventTypes.ACTION_RECORDED, 1,
                JsonMapper.builder().build().valueToTree(envelope))).isEmpty();
    }

    @Test
    void uncheckedExceptionLeavesNoRowAndNoEvent() {
        var failure = new IllegalArgumentException("refused");

        assertThatThrownBy(() -> things.saveThenThrow("T-1", failure)).isSameAs(failure);

        assertNothingStored();
        assertThat(outbox.events).isEmpty();
    }

    @Test
    void checkedExceptionWithRollbackForLeavesNoRowAndNoEvent() {
        var failure = new IOException("refused");

        assertThatThrownBy(() -> things.saveThenThrowRollingBack("T-1", failure)).isSameAs(failure);

        assertNothingStored();
        assertThat(outbox.events).isEmpty();
    }

    @Test
    void checkedExceptionUnderPlainTransactionalLeavesNoRowAndNoEvent() {
        var failure = new IOException("refused");

        assertThatThrownBy(() -> things.saveThenThrow("T-1", failure)).isSameAs(failure);

        assertNothingStored();
        assertThat(outbox.events).isEmpty();
    }

    @Test
    void signedInUserWithoutAnIdFailsAndRollsBack() {
        signIn(null, List.of("officer"), null);

        assertThatThrownBy(() -> things.save("T-1"))
                .isInstanceOf(IllegalStateException.class).hasMessageContaining("thing.save");

        assertNothingStored();
        assertThat(outbox.events).isEmpty();
    }

    @Test
    void failureToStoreTheEventRollsTheRowBack() {
        outbox.failure = new IllegalStateException("outbox down");

        assertThatThrownBy(() -> things.save("T-1")).isSameAs(outbox.failure);

        assertNothingStored();
    }

    @Test
    void subjectExpressionGivingNullFailsAndRollsBack() {
        assertThatThrownBy(() -> things.saveWithoutSubject("T-1", null))
                .isInstanceOf(IllegalStateException.class).hasMessageContaining("thing.save");

        assertNothingStored();
        assertThat(outbox.events).isEmpty();
    }

    @Test
    void anOuterRollbackTakesTheRowAndTheEventWithIt() {
        new TransactionTemplate(transactions).executeWithoutResult(status -> {
            things.save("T-1");
            assertThat(rows("outbox")).containsExactly("T-1");
            status.setRollbackOnly();
        });

        assertNothingStored();
    }

    private void assertNothingStored() {
        assertThat(rows("thing")).isEmpty();
        assertThat(rows("outbox")).isEmpty();
    }

    private List<String> rows(String table) {
        return jdbc.sql("SELECT id FROM " + table).query(String.class).list();
    }

    private static void signIn(String userId, List<String> roles, String supplierId) {
        var jwt = Jwt.withTokenValue("t").header("alg", "none").subject(userId)
                .claim("realm_access", Map.of("roles", roles)).claim("supplier_id", supplierId).build();
        SecurityContextHolder.getContext().setAuthentication(new JwtAuthenticationToken(jwt));
    }

    static class Things {

        private final JdbcClient jdbc;

        Things(JdbcClient jdbc) {
            this.jdbc = jdbc;
        }

        @Audited(action = "thing.save", subjectType = "THING", subjectId = "#id")
        @Transactional
        public String save(String id) {
            insert(id);
            return "saved " + id;
        }

        @Audited(action = "thing.create", subjectType = "THING", subjectId = "#result")
        @Transactional
        public String create(String id) {
            insert(id);
            return "created " + id;
        }

        @Audited(action = "thing.save", subjectType = "THING", subjectId = "#subject")
        @Transactional
        public void saveWithoutSubject(String id, String subject) {
            insert(id);
        }

        @Audited(action = "thing.save", subjectType = "THING", subjectId = "#id")
        @Transactional
        public <E extends Exception> void saveThenThrow(String id, E failure) throws E, IOException {
            insert(id);
            throw failure;
        }

        @Audited(action = "thing.save", subjectType = "THING", subjectId = "#id")
        @Transactional(rollbackFor = IOException.class)
        public void saveThenThrowRollingBack(String id, IOException failure) throws IOException {
            insert(id);
            throw failure;
        }

        private void insert(String id) {
            jdbc.sql("INSERT INTO thing (id) VALUES (?)").param(id).update();
        }
    }

    /** Stands in for Modulith's outbox: a synchronous listener writing in the publishing transaction. */
    static class Outbox {

        final List<ActionRecorded> events = new ArrayList<>();
        RuntimeException failure;

        private final JdbcClient jdbc;

        Outbox(JdbcClient jdbc) {
            this.jdbc = jdbc;
        }

        @EventListener
        void on(ActionRecorded event) {
            jdbc.sql("INSERT INTO outbox (id) VALUES (?)").param(event.subjectId()).update();
            if (failure != null) {
                throw failure;
            }
            events.add(event);
        }
    }

    @Configuration(proxyBeanMethods = false)
    @EnableAutoConfiguration
    static class App {

        @Bean
        Things things(JdbcClient jdbc) {
            return new Things(jdbc);
        }

        @Bean
        Outbox outbox(JdbcClient jdbc) {
            return new Outbox(jdbc);
        }
    }
}
