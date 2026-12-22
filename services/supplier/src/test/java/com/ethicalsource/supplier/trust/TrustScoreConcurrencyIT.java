package com.ethicalsource.supplier.trust;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.ethicalsource.supplier.certificate.CertificateExpiryJob;
import com.ethicalsource.supplier.certificate.events.CertificateExpired;
import com.ethicalsource.supplier.supplier.TrustInput.AuditClosedInput;
import com.ethicalsource.supplier.supplier.TrustInput.CertificateExpiredInput;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.RequestPostProcessor;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;
import tools.jackson.databind.ObjectMapper;

// Outbox polling stays off (test default): module listeners run in-process, independent of Namastack.
@SpringBootTest(properties = {
        "esp.security.issuer=http://localhost:8180/realms/esp",
        "esp.security.jwk-set-uri=http://localhost:1/certs",
        "ESP_OTEL_ENABLED=false"})
@AutoConfigureMockMvc
@Testcontainers
class TrustScoreConcurrencyIT {

    @Container
    @ServiceConnection
    static PostgreSQLContainer postgres = new PostgreSQLContainer("postgres:18-alpine");

    @Autowired MockMvc mvc;
    @Autowired JdbcClient jdbc;
    @Autowired ObjectMapper json;
    @Autowired CertificateExpiryJob job;
    @Autowired TrustScoreService service;
    @Autowired ApplicationEventPublisher publisher;
    @MockitoSpyBean TrustPolicy policy;
    @Autowired TransactionTemplate tx;

    private static final RequestPostProcessor OFFICER = jwt().jwt(j -> j.subject("officer-1")
            .claim("realm_access", Map.of("roles", List.of("officer"))));

    private String approvedSupplier() throws Exception {
        var body = mvc.perform(post("/api/suppliers").with(OFFICER).contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"name":"Trust Ltd","country":"IN","contactEmail":"a@acme.example"}"""))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString();
        var id = json.readTree(body).get("id").asString();
        mvc.perform(post("/api/suppliers/{id}/approve", id).with(OFFICER)).andExpect(status().isOk());
        return id;
    }

    private void expiredCertificate(String supplierId, String number, LocalDate validTo) throws Exception {
        var body = mvc.perform(post("/api/suppliers/{id}/certificates", supplierId).with(OFFICER)
                        .contentType(MediaType.APPLICATION_JSON).content("""
                                {"standard":"GOTS","certificateNumber":"%s","issuer":"CU","materials":["COTTON"],
                                 "validFrom":"2020-01-01","validTo":"2099-01-01"}""".formatted(number)))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString();
        var certId = json.readTree(body).get("id").asString();
        mvc.perform(post("/api/suppliers/{s}/certificates/{c}/verify", supplierId, certId).with(OFFICER))
                .andExpect(status().isOk());
        jdbc.sql("UPDATE certificate SET valid_to = :d WHERE id = :id::uuid").param("d", validTo)
                .param("id", certId).update();
    }

    private int score(String id) {
        return jdbc.sql("SELECT trust_score FROM supplier WHERE id = :id").param("id", id).query(Integer.class)
                .single();
    }

    private long version(String id) {
        return jdbc.sql("SELECT version FROM supplier WHERE id = :id").param("id", id).query(Long.class).single();
    }

    private long rows(String id) {
        return jdbc.sql("SELECT count(*) FROM trust_score_change WHERE supplier_id = :id").param("id", id)
                .query(Long.class).single();
    }

    @Test
    void twoCertificatesExpiringTogetherEachCostTenPointsExactlyOnce() throws Exception {
        var today = LocalDate.of(2026, 12, 13);
        var id = approvedSupplier();
        expiredCertificate(id, "C-1", today.minusDays(1));
        expiredCertificate(id, "C-2", today.minusDays(1));
        long versionBefore = version(id);

        assertThat(job.expireDue(today)).isEqualTo(2);

        await().atMost(Duration.ofSeconds(30)).untilAsserted(() -> assertThat(score(id)).isEqualTo(50));
        assertThat(rows(id)).isEqualTo(2);
        assertThat(version(id)).isEqualTo(versionBefore + 2);
        assertThat(jdbc.sql("SELECT count(DISTINCT source_event_id) FROM trust_score_change WHERE supplier_id = :id")
                .param("id", id).query(Long.class).single()).isEqualTo(2);
    }

    @Test
    void replayedEventWithTheSameIdChangesNothing() throws Exception {
        var id = approvedSupplier();
        var event = new CertificateExpired(UUID.randomUUID(), Instant.now(), UUID.randomUUID(), id, "GOTS",
                LocalDate.of(2026, 12, 12));

        tx.executeWithoutResult(t -> publisher.publishEvent(event));
        await().atMost(Duration.ofSeconds(30)).untilAsserted(() -> assertThat(score(id)).isEqualTo(60));
        // The registry tracked the transaction-less listener and marked its publication complete
        await().atMost(Duration.ofSeconds(30)).untilAsserted(() -> assertThat(jdbc
                .sql("SELECT count(*) FROM event_publication WHERE completion_date IS NOT NULL "
                        + "AND listener_id LIKE '%TrustEventsListener%' AND serialized_event LIKE :p")
                .param("p", "%" + id + "%").query(Long.class).single()).isEqualTo(1));
        long versionAfterFirst = version(id);

        service.apply(id, new CertificateExpiredInput(), "direct replay", event.eventId());
        tx.executeWithoutResult(t -> publisher.publishEvent(event));
        Thread.sleep(1000);

        assertThat(rows(id)).isEqualTo(1);
        assertThat(score(id)).isEqualTo(60);
        assertThat(version(id)).isEqualTo(versionAfterFirst);
    }

    @Test
    void clampedDeltaStillRecordsTheEventSoAReplayIsSkipped() throws Exception {
        var id = approvedSupplier();
        jdbc.sql("UPDATE supplier SET trust_score = 0 WHERE id = :id").param("id", id).update();
        var failed = new AuditClosedInput("FAILED", 0, 0, 0);
        var eventId = UUID.randomUUID();

        service.apply(id, failed, "audit failed", eventId);
        service.apply(id, failed, "audit failed", eventId);

        assertThat(score(id)).isZero();
        assertThat(jdbc.sql("SELECT previous_score, new_score, delta FROM trust_score_change WHERE supplier_id = :id")
                .param("id", id).query((rs, n) -> List.of(rs.getInt(1), rs.getInt(2), rs.getInt(3))).list())
                .containsExactly(List.of(0, 0, 0));
    }

    @Test
    void conflictingWriteIsRetriedInAFreshTransactionThatReloadsTheSupplier() throws Exception {
        var id = approvedSupplier();
        Mockito.clearInvocations(policy);
        var txIds = new CopyOnWriteArrayList<Long>();
        // deltaFor runs after the supplier is loaded and before it is saved: the first attempt loses the race
        doAnswer(inv -> {
            txIds.add(jdbc.sql("SELECT txid_current()").query(Long.class).single());
            if (txIds.size() == 1) {
                jdbc.sql("UPDATE supplier SET version = version + 1 WHERE id = :id").param("id", id).update();
            }
            return inv.callRealMethod();
        }).when(policy).deltaFor(any());

        service.apply(id, new CertificateExpiredInput(), "expired", UUID.randomUUID());

        verify(policy, times(2)).deltaFor(new CertificateExpiredInput());
        assertThat(txIds).hasSize(2).doesNotHaveDuplicates();
        assertThat(score(id)).isEqualTo(60);
        assertThat(rows(id)).isEqualTo(1);
    }

    @Test
    void twoChangesLoadingTheSameVersionBothLandAndOneRetries() throws Exception {
        var id = approvedSupplier();
        long versionBefore = version(id);
        Mockito.clearInvocations(policy);
        var barrier = new CyclicBarrier(2);
        var calls = new AtomicInteger();
        // Both first attempts hold the same loaded version before either saves; retries skip the barrier
        doAnswer(inv -> {
            if (calls.incrementAndGet() <= 2) {
                barrier.await(10, TimeUnit.SECONDS);
            }
            return inv.callRealMethod();
        }).when(policy).deltaFor(any());

        var pool = Executors.newFixedThreadPool(2);
        try {
            var first = pool.submit(() -> service.apply(id, new CertificateExpiredInput(), "a", UUID.randomUUID()));
            var second = pool.submit(() -> service.apply(id, new CertificateExpiredInput(), "b", UUID.randomUUID()));
            first.get(30, TimeUnit.SECONDS);
            second.get(30, TimeUnit.SECONDS);
        } finally {
            pool.shutdownNow();
        }

        assertThat(score(id)).isEqualTo(50);
        assertThat(rows(id)).isEqualTo(2);
        assertThat(version(id)).isEqualTo(versionBefore + 2);
        assertThat(calls.get()).isGreaterThanOrEqualTo(3);
    }
}
