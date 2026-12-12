package com.ethicalsource.supplier.certificate;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;
import com.ethicalsource.supplier.certificate.events.CertificateExpired;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.event.EventListener;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.RequestPostProcessor;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;
import tools.jackson.databind.ObjectMapper;

@SpringBootTest(properties = {
        "esp.security.issuer=http://localhost:8180/realms/esp",
        "esp.security.jwk-set-uri=http://localhost:1/certs",
        "ESP_OTEL_ENABLED=false"})
@AutoConfigureMockMvc
@Import(CertificateExpiryJobIT.Config.class)
@Testcontainers
class CertificateExpiryJobIT {

    @Container
    @ServiceConnection
    static PostgreSQLContainer postgres = new PostgreSQLContainer("postgres:18-alpine");

    @Autowired MockMvc mvc;
    @Autowired JdbcClient jdbc;
    @Autowired ObjectMapper json;
    @Autowired CertificateExpiryJob job;
    @Autowired Captured captured;

    private static final RequestPostProcessor OFFICER = jwt().jwt(j -> j.subject("officer-1")
            .claim("realm_access", Map.of("roles", List.of("officer"))));

    private String supplier() throws Exception {
        var body = mvc.perform(post("/api/suppliers").with(OFFICER).contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"name":"Expiry Ltd","country":"IN","contactEmail":"a@acme.example"}"""))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString();
        return json.readTree(body).get("id").asString();
    }

    private String verifiedCertificate(String supplierId, String number, LocalDate validTo) throws Exception {
        var body = mvc.perform(post("/api/suppliers/{id}/certificates", supplierId).with(OFFICER)
                        .contentType(MediaType.APPLICATION_JSON).content("""
                                {"standard":"GOTS","certificateNumber":"%s","issuer":"CU","materials":["COTTON"],
                                 "validFrom":"2020-01-01","validTo":"2099-01-01"}""".formatted(number)))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString();
        var id = json.readTree(body).get("id").asString();
        mvc.perform(post("/api/suppliers/{s}/certificates/{c}/verify", supplierId, id).with(OFFICER))
                .andExpect(status().isOk());
        // Verification forbids past validTo, so the lapse is backdated directly
        jdbc.sql("UPDATE certificate SET valid_to = :d WHERE id = :id::uuid").param("d", validTo).param("id", id)
                .update();
        return id;
    }

    private long expiredEventCount(String supplierId) {
        return captured.expired.stream().filter(e -> e.supplierId().equals(supplierId)).count();
    }

    // Outbox processing is off in this IT, so listen to the published domain events directly
    static class Captured {
        final List<CertificateExpired> expired = new CopyOnWriteArrayList<>();

        @EventListener
        void on(CertificateExpired event) {
            expired.add(event);
        }
    }

    @TestConfiguration
    static class Config {
        @Bean
        Captured captured() {
            return new Captured();
        }
    }

    @Test
    void expiresOnlyLapsedVerifiedCertificatesAndEmitsOneEventEach() throws Exception {
        var today = LocalDate.of(2026, 12, 13);
        var sup = supplier();
        var lapsed = verifiedCertificate(sup, "E-1", today.minusDays(1));
        var current = verifiedCertificate(sup, "E-2", today);

        int count = job.expireDue(today);

        assertThat(count).isEqualTo(1);
        assertThat(statusOf(lapsed)).isEqualTo("EXPIRED");
        assertThat(statusOf(current)).isEqualTo("VERIFIED");
        assertThat(expiredEventCount(sup)).isEqualTo(1);
        assertThat(job.expireDue(today)).isZero();
        assertThat(expiredEventCount(sup)).isEqualTo(1);
    }

    private String statusOf(String id) {
        return jdbc.sql("SELECT status FROM certificate WHERE id = :id::uuid").param("id", id)
                .query(String.class).single();
    }
}
