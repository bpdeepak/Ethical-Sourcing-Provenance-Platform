package com.ethicalsource.provenance;

import static com.github.tomakehurst.wiremock.client.WireMock.aResponse;
import static com.github.tomakehurst.wiremock.client.WireMock.get;
import static com.github.tomakehurst.wiremock.client.WireMock.post;
import static com.github.tomakehurst.wiremock.client.WireMock.urlPathEqualTo;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;

import com.github.tomakehurst.wiremock.WireMockServer;
import com.github.tomakehurst.wiremock.core.WireMockConfiguration;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.RequestPostProcessor;
import org.testcontainers.kafka.KafkaContainer;
import org.testcontainers.postgresql.PostgreSQLContainer;
import tools.jackson.databind.ObjectMapper;

/** Base for provenance ITs: one Postgres, Kafka, WireMock and Spring context shared by every subclass. */
@SpringBootTest(properties = {
        "esp.security.issuer=http://localhost:8180/realms/esp",
        "esp.security.jwk-set-uri=http://localhost:1/certs",
        "ESP_OTEL_ENABLED=false"})
@AutoConfigureMockMvc
public abstract class ProvenanceIT {

    static final PostgreSQLContainer POSTGRES = new PostgreSQLContainer("postgres:18-alpine");
    static final KafkaContainer KAFKA = new KafkaContainer("apache/kafka:4.4.0");
    protected static final WireMockServer WIREMOCK = new WireMockServer(WireMockConfiguration.options().dynamicPort());

    static {
        POSTGRES.start();
        KAFKA.start();
        WIREMOCK.start();
    }

    @DynamicPropertySource
    static void properties(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", POSTGRES::getJdbcUrl);
        registry.add("spring.datasource.username", POSTGRES::getUsername);
        registry.add("spring.datasource.password", POSTGRES::getPassword);
        registry.add("spring.kafka.bootstrap-servers", KAFKA::getBootstrapServers);
        registry.add("esp.supplier.url", WIREMOCK::baseUrl);
        registry.add("spring.security.oauth2.client.provider.esp.token-uri",
                () -> WIREMOCK.baseUrl() + "/realms/esp/protocol/openid-connect/token");
        registry.add("spring.security.oauth2.client.registration.esp-provenance.client-secret", () -> "test-secret");
    }

    @Autowired protected MockMvc mvc;
    @Autowired protected ObjectMapper json;

    @BeforeEach
    void resetWireMock() {
        WIREMOCK.resetAll();
        stubToken();
    }

    protected static RequestPostProcessor supplier(String supplierId) {
        return token("supplier", supplierId);
    }

    protected static RequestPostProcessor officer() {
        return token("officer", null);
    }

    protected static RequestPostProcessor auditor() {
        return token("auditor", null);
    }

    private static RequestPostProcessor token(String role, String supplierId) {
        return jwt().jwt(j -> {
            j.subject("user-1").claim("realm_access", Map.of("roles", List.of(role)));
            if (supplierId != null) {
                j.claim("supplier_id", supplierId);
            }
        });
    }

    protected static void stubEligible(String supplierId) {
        WIREMOCK.stubFor(get(urlPathEqualTo("/api/suppliers/" + supplierId + "/eligibility"))
                .willReturn(eligibilityResponse(supplierId, "COTTON", true)));
    }

    protected static void stubEligibility(String supplierId, String material, boolean eligible, String... reasons) {
        WIREMOCK.stubFor(get(urlPathEqualTo("/api/suppliers/" + supplierId + "/eligibility"))
                .willReturn(eligibilityResponse(supplierId, material, eligible, reasons)));
    }

    protected static void stubToken() {
        WIREMOCK.stubFor(post(urlPathEqualTo("/realms/esp/protocol/openid-connect/token"))
                .willReturn(aResponse().withHeader("Content-Type", "application/json")
                        .withBody("{\"access_token\":\"stub-token\",\"token_type\":\"Bearer\",\"expires_in\":300}")));
    }

    private static com.github.tomakehurst.wiremock.client.ResponseDefinitionBuilder eligibilityResponse(
            String supplierId, String material, boolean eligible, String... reasons) {
        var reasonList = String.join(",", java.util.Arrays.stream(reasons).map(r -> "\"" + r + "\"").toList());
        return aResponse().withHeader("Content-Type", "application/json").withBody("""
                {"supplierId":"%s","material":"%s","eligible":%s,"status":"%s","reasons":[%s],"certificates":[],\
                "checkedAt":"2026-12-13T00:00:00Z"}"""
                .formatted(supplierId, material, eligible, eligible ? "APPROVED" : "SUSPENDED", reasonList));
    }
}
