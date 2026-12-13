package com.ethicalsource.supplier.trust;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doAnswer;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.ethicalsource.supplier.certificate.events.CertificateExpired;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.RequestPostProcessor;
import org.springframework.transaction.support.TransactionTemplate;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;
import tools.jackson.databind.ObjectMapper;

@SpringBootTest(properties = {
        "esp.security.issuer=http://localhost:8180/realms/esp",
        "esp.security.jwk-set-uri=http://localhost:1/certs",
        "esp.trust.resubmit.min-age=PT0S",
        "ESP_OTEL_ENABLED=false"})
@AutoConfigureMockMvc
@Testcontainers
class TrustResubmissionIT {

    @Container
    @ServiceConnection
    static PostgreSQLContainer postgres = new PostgreSQLContainer("postgres:18-alpine");

    @Autowired MockMvc mvc;
    @Autowired JdbcClient jdbc;
    @Autowired ObjectMapper json;
    @Autowired ApplicationEventPublisher publisher;
    @Autowired TransactionTemplate tx;
    @Autowired StaleTrustEventsResubmitter resubmitter;
    @MockitoSpyBean TrustPolicy policy;

    private static final RequestPostProcessor OFFICER = jwt().jwt(j -> j.subject("officer-1")
            .claim("realm_access", Map.of("roles", List.of("officer"))));

    private String approvedSupplier() throws Exception {
        var body = mvc.perform(post("/api/suppliers").with(OFFICER).contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"name":"Resubmit Ltd","country":"IN","contactEmail":"a@acme.example"}"""))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString();
        var id = json.readTree(body).get("id").asString();
        mvc.perform(post("/api/suppliers/{id}/approve", id).with(OFFICER)).andExpect(status().isOk());
        return id;
    }

    private int score(String id) {
        return jdbc.sql("SELECT trust_score FROM supplier WHERE id = :id").param("id", id).query(Integer.class)
                .single();
    }

    private long publications(String id, boolean completed) {
        return jdbc.sql("SELECT count(*) FROM event_publication WHERE listener_id LIKE '%TrustEventsListener%' "
                        + "AND serialized_event LIKE :p AND (completion_date IS NOT NULL) = :c")
                .param("p", "%" + id + "%").param("c", completed).query(Long.class).single();
    }

    @Test
    void incompletePublicationIsResubmittedAndTheScoreDropsExactlyOnce() throws Exception {
        var id = approvedSupplier();
        var calls = new AtomicInteger();
        // A non-retryable failure on the first run leaves the publication incomplete, like a lost listener
        doAnswer(inv -> {
            if (calls.incrementAndGet() == 1) {
                throw new IllegalStateException("simulated listener failure");
            }
            return inv.callRealMethod();
        }).when(policy).deltaFor(any());
        var event = new CertificateExpired(UUID.randomUUID(), Instant.now(), UUID.randomUUID(), id, "GOTS",
                LocalDate.of(2026, 12, 12));

        tx.executeWithoutResult(t -> publisher.publishEvent(event));
        await().atMost(Duration.ofSeconds(30)).untilAsserted(() -> assertThat(calls.get()).isEqualTo(1));
        await().atMost(Duration.ofSeconds(30)).untilAsserted(() -> assertThat(publications(id, false)).isEqualTo(1));
        assertThat(score(id)).isEqualTo(70);

        resubmitter.resubmit();

        await().atMost(Duration.ofSeconds(30)).untilAsserted(() -> assertThat(score(id)).isEqualTo(60));
        await().atMost(Duration.ofSeconds(30)).untilAsserted(() -> assertThat(publications(id, true)).isEqualTo(1));
        assertThat(publications(id, false)).isZero();

        resubmitter.resubmit();
        Thread.sleep(1000);
        assertThat(score(id)).isEqualTo(60);
        assertThat(jdbc.sql("SELECT count(*) FROM trust_score_change WHERE supplier_id = :id").param("id", id)
                .query(Long.class).single()).isEqualTo(1);
    }
}
