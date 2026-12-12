package com.ethicalsource.supplier.trust;

import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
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
@Testcontainers
class TrustHistoryApiIT {

    @Container
    @ServiceConnection
    static PostgreSQLContainer postgres = new PostgreSQLContainer("postgres:18-alpine");

    @Autowired MockMvc mvc;
    @Autowired JdbcClient jdbc;
    @Autowired ObjectMapper json;

    private static RequestPostProcessor token(String role, String supplierId) {
        return jwt().jwt(j -> {
            j.subject("user-1").claim("realm_access", Map.of("roles", List.of(role)));
            if (supplierId != null) {
                j.claim("supplier_id", supplierId);
            }
        });
    }

    private static final RequestPostProcessor OFFICER = token("officer", null);
    private static final RequestPostProcessor AUDITOR = token("auditor", null);

    private String supplier() throws Exception {
        var body = mvc.perform(post("/api/suppliers").with(OFFICER).contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"name":"History Ltd","country":"IN","contactEmail":"a@acme.example"}"""))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString();
        return json.readTree(body).get("id").asString();
    }

    private void change(String supplierId, int from, int to, String at) {
        jdbc.sql("""
                INSERT INTO trust_score_change (id, supplier_id, previous_score, new_score, delta, cause, reason,
                    source_event_id, created_at)
                VALUES (:id, :s, :from, :to, :delta, 'CERTIFICATE_EXPIRED', :reason, :src, :at::timestamptz)""")
                .param("id", UUID.randomUUID()).param("s", supplierId).param("from", from).param("to", to)
                .param("delta", to - from).param("reason", "reason " + to).param("src", UUID.randomUUID())
                .param("at", at).update();
    }

    @Test
    void ownerReadsOwnHistoryNewestFirst() throws Exception {
        var id = supplier();
        change(id, 70, 60, "2026-12-01T10:00:00Z");
        change(id, 60, 50, "2026-12-02T10:00:00Z");

        mvc.perform(get("/api/suppliers/{id}/trust-score/history", id).with(token("supplier", id)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(2))
                .andExpect(jsonPath("$[0].newScore").value(50))
                .andExpect(jsonPath("$[0].previousScore").value(60))
                .andExpect(jsonPath("$[0].delta").value(-10))
                .andExpect(jsonPath("$[0].cause").value("CERTIFICATE_EXPIRED"))
                .andExpect(jsonPath("$[1].newScore").value(60));
    }

    @Test
    void officerAndAuditorCanReadAnyHistory() throws Exception {
        var id = supplier();

        mvc.perform(get("/api/suppliers/{id}/trust-score/history", id).with(OFFICER)).andExpect(status().isOk());
        mvc.perform(get("/api/suppliers/{id}/trust-score/history", id).with(AUDITOR))
                .andExpect(status().isOk()).andExpect(jsonPath("$.length()").value(0));
    }

    @Test
    void anotherSupplierIsForbidden() throws Exception {
        var id = supplier();
        var other = supplier();

        mvc.perform(get("/api/suppliers/{id}/trust-score/history", id).with(token("supplier", other)))
                .andExpect(status().isForbidden());
    }

    @Test
    void unknownSupplierIs404() throws Exception {
        mvc.perform(get("/api/suppliers/SUP-999/trust-score/history").with(OFFICER))
                .andExpect(status().isNotFound());
    }
}
