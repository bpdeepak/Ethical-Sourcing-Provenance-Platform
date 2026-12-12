package com.ethicalsource.supplier;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import dasniko.testcontainers.keycloak.KeycloakContainer;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.keycloak.admin.client.CreatedResponseUtil;
import org.keycloak.representations.idm.ClientRepresentation;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.testcontainers.utility.MountableFile;
import tools.jackson.databind.ObjectMapper;

/**
 * Real Keycloak. Keycloak derives the issuer from the request host, so tokens are fetched via
 * localhost while keys are fetched via 127.0.0.1: public issuer and JWKS host differ, as in a deployment.
 */
@SpringBootTest(properties = {"ESP_OTEL_ENABLED=false",
        // Identity-only test: no database, so readiness must not require db.
        "management.endpoint.health.group.readiness.include=readinessState",
        "spring.autoconfigure.exclude=org.springframework.boot.jdbc.autoconfigure.DataSourceAutoConfiguration,"
                + "org.springframework.boot.flyway.autoconfigure.FlywayAutoConfiguration"},
        webEnvironment = SpringBootTest.WebEnvironment.MOCK)
@AutoConfigureMockMvc
class KeycloakTokenIT {

    static final KeycloakContainer KEYCLOAK = new KeycloakContainer("quay.io/keycloak/keycloak:26.8.2")
            .withCopyFileToContainer(MountableFile.forHostPath("../../deploy/keycloak/realm-esp.json"),
                    "/opt/keycloak/data/import/realm-esp.json");

    static {
        KEYCLOAK.start();
    }

    @DynamicPropertySource
    static void security(DynamicPropertyRegistry registry) {
        registry.add("esp.security.issuer", () -> publicBase() + "/realms/esp");
        registry.add("esp.security.jwk-set-uri",
                () -> "http://127.0.0.1:" + KEYCLOAK.getHttpPort() + "/realms/esp/protocol/openid-connect/certs");
    }

    static String publicBase() {
        return "http://localhost:" + KEYCLOAK.getHttpPort();
    }

    @Autowired MockMvc mvc;

    @Test
    void realTokenFromRealmIsAcceptedAndClaimsMapped() throws Exception {
        var token = passwordGrant("esp-dev", "supplier.cotton@demo.esp");

        mvc.perform(get("/api/suppliers/me").header("Authorization", "Bearer " + token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.supplierId").value("SUP-001"))
                .andExpect(jsonPath("$.roles[0]").value("SUPPLIER"));
    }

    @Test
    void tokenForOtherAudienceIsRejected() throws Exception {
        // Both realm clients carry the esp-api audience, so make a client without the mapper.
        var client = new ClientRepresentation();
        client.setClientId("no-audience");
        client.setPublicClient(true);
        client.setDirectAccessGrantsEnabled(true);
        client.setEnabled(true);
        try (var response = KEYCLOAK.getKeycloakAdminClient().realm("esp").clients().create(client)) {
            assertThat(CreatedResponseUtil.getCreatedId(response)).isNotBlank();
        }
        var token = passwordGrant("no-audience", "supplier.cotton@demo.esp");

        mvc.perform(get("/api/suppliers/me").header("Authorization", "Bearer " + token))
                .andExpect(status().isUnauthorized());
    }

    private static String passwordGrant(String clientId, String username) throws Exception {
        var form = Map.of("grant_type", "password", "client_id", clientId,
                "username", username, "password", "demo1234");
        var body = String.join("&", form.entrySet().stream()
                .map(e -> e.getKey() + "=" + URLEncoder.encode(e.getValue(), StandardCharsets.UTF_8)).toList());
        var request = HttpRequest.newBuilder(URI.create(publicBase() + "/realms/esp/protocol/openid-connect/token"))
                .header("Content-Type", "application/x-www-form-urlencoded")
                .POST(HttpRequest.BodyPublishers.ofString(body)).build();
        var response = HttpClient.newHttpClient().send(request, HttpResponse.BodyHandlers.ofString());
        assertThat(response.statusCode()).as(response.body()).isEqualTo(200);
        return (String) new ObjectMapper().readValue(response.body(), Map.class).get("access_token");
    }
}
