package com.ethicalsource.supplier.certificate;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doReturn;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import org.hamcrest.Matchers;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.RequestPostProcessor;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;
import tools.jackson.databind.ObjectMapper;

/** Exercises the unique-index race branch by blinding the up-front duplicate check. */
@SpringBootTest(properties = {
        "esp.security.issuer=http://localhost:8180/realms/esp",
        "esp.security.jwk-set-uri=http://localhost:1/certs",
        "ESP_OTEL_ENABLED=false"})
@AutoConfigureMockMvc
@Testcontainers
class CertificateDuplicateRaceIT {

    @Container
    @ServiceConnection
    static PostgreSQLContainer postgres = new PostgreSQLContainer("postgres:18-alpine");

    @Autowired MockMvc mvc;
    @Autowired JdbcClient jdbc;
    @Autowired ObjectMapper json;
    @MockitoSpyBean CertificateRepository repository;

    private static final RequestPostProcessor OFFICER = jwt().jwt(j -> j.subject("officer-1")
            .claim("realm_access", Map.of("roles", List.of("officer"))));

    private static final String BODY = """
            {"standard":"GOTS","certificateNumber":"RACE-1","issuer":"CU","materials":["COTTON"],
             "validFrom":"2026-01-01","validTo":"2030-01-01"}""";

    private String supplier(String name) throws Exception {
        var body = mvc.perform(post("/api/suppliers").with(OFFICER).contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"name":"%s","country":"IN","contactEmail":"a@acme.example"}""".formatted(name)))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString();
        return json.readTree(body).get("id").asString();
    }

    private int submitStatus(String supplierId, String body) throws Exception {
        return mvc.perform(post("/api/suppliers/{id}/certificates", supplierId).with(OFFICER)
                        .contentType(MediaType.APPLICATION_JSON).content(body))
                .andReturn().getResponse().getStatus();
    }

    @Test
    void uniqueIndexViolationPastTheExistsCheckIs409Duplicate() throws Exception {
        var a = supplier("Race A");
        var b = supplier("Race B");
        doReturn(false).when(repository).existsByStandardAndCertificateNumberAndStatusIn(any(), any(), any());
        assertThat(submitStatus(a, BODY.replace("RACE-1", "RACE-SEQ"))).isEqualTo(201);

        mvc.perform(post("/api/suppliers/{id}/certificates", b).with(OFFICER)
                        .contentType(MediaType.APPLICATION_JSON).content(BODY.replace("RACE-1", "RACE-SEQ")))
                .andExpect(status().isConflict())
                .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers
                        .jsonPath("$.type").value(Matchers.endsWith("duplicate")));
    }

    @Test
    void concurrentSubmitsOfTheSameNumberGiveOneCreatedAndOneConflict() throws Exception {
        var a = supplier("Race C");
        var b = supplier("Race D");
        doReturn(false).when(repository).existsByStandardAndCertificateNumberAndStatusIn(any(), any(), any());
        var start = new CountDownLatch(1);
        var statuses = new ArrayList<Integer>();
        try (var pool = Executors.newFixedThreadPool(2)) {
            var futures = List.of(a, b).stream().map(id -> pool.submit(() -> {
                start.await();
                return submitStatus(id, BODY);
            })).toList();
            start.countDown();
            for (var f : futures) {
                statuses.add(f.get());
            }
        }

        assertThat(statuses).containsExactlyInAnyOrder(201, 409);
        assertThat(jdbc.sql("SELECT count(*) FROM certificate WHERE certificate_number = 'RACE-1'")
                .query(Integer.class).single()).isEqualTo(1);
    }
}
