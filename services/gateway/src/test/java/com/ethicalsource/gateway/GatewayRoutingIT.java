package com.ethicalsource.gateway;

import static com.github.tomakehurst.wiremock.client.WireMock.aResponse;
import static com.github.tomakehurst.wiremock.client.WireMock.equalTo;
import static com.github.tomakehurst.wiremock.client.WireMock.getRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.matching;
import static com.github.tomakehurst.wiremock.client.WireMock.urlEqualTo;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.Date;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;

@SpringBootTest
@AutoConfigureMockMvc
class GatewayRoutingIT {

    @DynamicPropertySource
    static void infra(DynamicPropertyRegistry registry) {
        GatewayTestInfra.register(registry);
    }

    @Autowired MockMvc mvc;

    @BeforeEach
    void resetUpstream() {
        if (!GatewayTestInfra.SUPPLIER.isRunning()) {
            GatewayTestInfra.SUPPLIER.start();
        }
        GatewayTestInfra.SUPPLIER.resetAll();
        GatewayTestInfra.SUPPLIER.stubFor(com.github.tomakehurst.wiremock.client.WireMock.get("/api/suppliers/me").willReturn(aResponse()
                .withHeader("Content-Type", "application/json").withBody("{\"userId\":\"u\"}")));
    }

    @AfterEach
    void restoreUpstream() {
        if (!GatewayTestInfra.SUPPLIER.isRunning()) {
            GatewayTestInfra.SUPPLIER.start();
        }
        if (!GatewayTestInfra.PROVENANCE.isRunning()) {
            GatewayTestInfra.PROVENANCE.start();
        }
    }

    @Test
    void routesSupplierRequestsUpstreamWithTokenAndRequestId() throws Exception {
        var token = GatewayTestInfra.token("user-" + UUID.randomUUID());

        mvc.perform(get("/api/suppliers/me").header("Authorization", "Bearer " + token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.userId").value("u"))
                .andExpect(header().exists("X-Request-Id"));

        GatewayTestInfra.SUPPLIER.verify(getRequestedFor(urlEqualTo("/api/suppliers/me"))
                .withHeader("Authorization", equalTo("Bearer " + token))
                .withHeader("X-Request-Id", matching("[0-9a-f-]{36}")));
    }

    @Test
    void routesProvenanceRequestsToTheProvenanceUpstream() throws Exception {
        GatewayTestInfra.PROVENANCE.stubFor(com.github.tomakehurst.wiremock.client.WireMock.get("/api/provenance/assets/1")
                .willReturn(aResponse().withHeader("Content-Type", "application/json").withBody("{\"id\":\"1\"}")));
        var token = GatewayTestInfra.token("user-" + UUID.randomUUID());

        mvc.perform(get("/api/provenance/assets/1").header("Authorization", "Bearer " + token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value("1"));

        GatewayTestInfra.PROVENANCE.verify(getRequestedFor(urlEqualTo("/api/provenance/assets/1"))
                .withHeader("Authorization", equalTo("Bearer " + token)));
        GatewayTestInfra.SUPPLIER.verify(0, getRequestedFor(urlEqualTo("/api/provenance/assets/1")));
    }

    @Test
    void routesComplianceRequestsToTheComplianceUpstream() throws Exception {
        GatewayTestInfra.COMPLIANCE.stubFor(com.github.tomakehurst.wiremock.client.WireMock.get("/api/compliance/rules")
                .willReturn(aResponse().withHeader("Content-Type", "application/json").withBody("[]")));
        var token = GatewayTestInfra.token("user-" + UUID.randomUUID());

        mvc.perform(get("/api/compliance/rules").header("Authorization", "Bearer " + token))
                .andExpect(status().isOk());

        GatewayTestInfra.COMPLIANCE.verify(getRequestedFor(urlEqualTo("/api/compliance/rules"))
                .withHeader("Authorization", equalTo("Bearer " + token)));
        GatewayTestInfra.PROVENANCE.verify(0, getRequestedFor(urlEqualTo("/api/compliance/rules")));
    }

    @ParameterizedTest
    @ValueSource(strings = {"/api/notifications/unread-count", "/api/actions"})
    void routesInboxAndActionLogRequestsToTheNotificationUpstream(String path) throws Exception {
        GatewayTestInfra.NOTIFICATION.stubFor(com.github.tomakehurst.wiremock.client.WireMock.get(path)
                .willReturn(aResponse().withHeader("Content-Type", "application/json").withBody("{}")));
        var token = GatewayTestInfra.token("user-" + UUID.randomUUID());

        mvc.perform(get(path).header("Authorization", "Bearer " + token))
                .andExpect(status().isOk());

        GatewayTestInfra.NOTIFICATION.verify(getRequestedFor(urlEqualTo(path))
                .withHeader("Authorization", equalTo("Bearer " + token)));
        GatewayTestInfra.COMPLIANCE.verify(0, getRequestedFor(urlEqualTo(path)));
    }

    @Test
    void keepsCallerRequestId() throws Exception {
        var token = GatewayTestInfra.token("user-" + UUID.randomUUID());

        mvc.perform(get("/api/suppliers/me").header("Authorization", "Bearer " + token)
                        .header("X-Request-Id", "abc"))
                .andExpect(status().isOk())
                .andExpect(header().string("X-Request-Id", "abc"));

        GatewayTestInfra.SUPPLIER.verify(getRequestedFor(urlEqualTo("/api/suppliers/me"))
                .withHeader("X-Request-Id", equalTo("abc")));
    }

    @Test
    void replacesUnsafeCallerRequestId() throws Exception {
        mvc.perform(get("/api/suppliers/me").header("X-Request-Id", "bad id\twith spaces"))
                .andExpect(header().string("X-Request-Id", matchesUuid()));
    }

    @Test
    void missingTokenIs401ProblemJsonAndNeverHitsUpstream() throws Exception {
        mvc.perform(get("/api/suppliers/me"))
                .andExpect(status().isUnauthorized())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(header().exists("X-Request-Id"));

        GatewayTestInfra.SUPPLIER.verify(0, getRequestedFor(urlEqualTo("/api/suppliers/me")));
    }

    @Test
    void expiredTokenIs401ProblemJson() throws Exception {
        var expired = GatewayTestInfra.token("user-1", new Date(System.currentTimeMillis() - 3_600_000));

        mvc.perform(get("/api/suppliers/me").header("Authorization", "Bearer " + expired))
                .andExpect(status().isUnauthorized())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON));

        GatewayTestInfra.SUPPLIER.verify(0, getRequestedFor(urlEqualTo("/api/suppliers/me")));
    }

    @Test
    void upstreamDownIs503ProblemJson() throws Exception {
        GatewayTestInfra.SUPPLIER.stop();
        var token = GatewayTestInfra.token("user-" + UUID.randomUUID());

        mvc.perform(get("/api/suppliers/me").header("Authorization", "Bearer " + token))
                .andExpect(status().isServiceUnavailable())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.type").value("https://errors.ethicalsource.dev/upstream-unavailable"));
    }

    @Test
    void provenanceUpstreamDownIs503ProblemJson() throws Exception {
        GatewayTestInfra.PROVENANCE.stop();
        var token = GatewayTestInfra.token("user-" + UUID.randomUUID());

        mvc.perform(get("/api/provenance/assets").header("Authorization", "Bearer " + token))
                .andExpect(status().isServiceUnavailable())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.type").value("https://errors.ethicalsource.dev/upstream-unavailable"));
    }

    @Test
    void publicPathNeedsNoToken() throws Exception {
        // No public route exists yet; 404 (not 401) proves the security chain let it through.
        mvc.perform(get("/api/public/anything")).andExpect(status().isNotFound());
    }

    private static org.hamcrest.Matcher<String> matchesUuid() {
        return org.hamcrest.Matchers.matchesPattern("[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}");
    }
}
