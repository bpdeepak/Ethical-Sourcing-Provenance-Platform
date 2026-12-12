package com.ethicalsource.platform.security;

import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.github.tomakehurst.wiremock.WireMockServer;
import com.github.tomakehurst.wiremock.client.WireMock;
import com.github.tomakehurst.wiremock.core.WireMockConfiguration;
import com.nimbusds.jose.JOSEException;
import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.JWSHeader;
import com.nimbusds.jose.crypto.RSASSASigner;
import com.nimbusds.jose.jwk.JWKSet;
import com.nimbusds.jose.jwk.RSAKey;
import com.nimbusds.jose.jwk.gen.RSAKeyGenerator;
import com.nimbusds.jwt.JWTClaimsSet;
import com.nimbusds.jwt.SignedJWT;
import java.util.Date;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.Test;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.SpringBootConfiguration;
import org.springframework.boot.autoconfigure.EnableAutoConfiguration;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.config.annotation.method.configuration.EnableMethodSecurity;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

@SpringBootTest(properties = "esp.security.issuer=http://localhost:8180/realms/esp")
@AutoConfigureMockMvc
class PlatformSecurityAutoConfigurationTest {

    @SpringBootConfiguration
    @EnableAutoConfiguration
    @EnableMethodSecurity
    static class TestApp {
        @RestController
        static class Probe {
            @GetMapping("/probe")
            String probe(CurrentUser user) {
                return "user=" + user.userId() + ",supplier=" + user.supplierId();
            }

            @GetMapping("/probe-officer")
            @PreAuthorize("hasRole('OFFICER')")
            String officerOnly() {
                return "ok";
            }
        }
    }

    private static final RSAKey KEY = generateKey();
    private static final WireMockServer JWKS = new WireMockServer(WireMockConfiguration.options().dynamicPort());

    static {
        JWKS.start();
        JWKS.stubFor(WireMock.get(WireMock.urlEqualTo("/certs")).willReturn(WireMock.aResponse()
                .withHeader("Content-Type", "application/json")
                .withBody(new JWKSet(KEY.toPublicJWK()).toString())));
    }

    private static RSAKey generateKey() {
        try {
            return new RSAKeyGenerator(2048).keyID("k1").generate();
        } catch (JOSEException e) {
            throw new IllegalStateException(e);
        }
    }

    @DynamicPropertySource
    static void jwkSetUri(DynamicPropertyRegistry registry) {
        registry.add("esp.security.jwk-set-uri", () -> JWKS.baseUrl() + "/certs");
    }

    @AfterAll
    static void stopJwks() {
        JWKS.stop();
    }

    @Autowired
    MockMvc mvc;

    @Test
    void tokenWithoutSubjectGets401ProblemJson() throws Exception {
        var claims = new JWTClaimsSet.Builder().issuer("http://localhost:8180/realms/esp")
                .audience("esp-api").expirationTime(new Date(System.currentTimeMillis() + 3_600_000)).build();
        var jwt = new SignedJWT(new JWSHeader.Builder(JWSAlgorithm.RS256).keyID("k1").build(), claims);
        jwt.sign(new RSASSASigner(KEY));

        mvc.perform(get("/probe").header("Authorization", "Bearer " + jwt.serialize()))
                .andExpect(status().isUnauthorized())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON));
    }

    @Test
    void unauthenticatedRequestGets401ProblemJson() throws Exception {
        mvc.perform(get("/probe"))
                .andExpect(status().isUnauthorized())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.type").value(org.hamcrest.Matchers.endsWith("/unauthorized")));
    }

    @Test
    void garbageBearerTokenGets401ProblemJson() throws Exception {
        mvc.perform(get("/probe").header("Authorization", "Bearer not-a-jwt"))
                .andExpect(status().isUnauthorized())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON));
    }

    @Test
    void healthIsPublic() throws Exception {
        mvc.perform(get("/actuator/health")).andExpect(status().isOk());
    }

    @Test
    void forbiddenIsProblemJson() throws Exception {
        mvc.perform(get("/probe-officer").with(jwt().authorities(new SimpleGrantedAuthority("ROLE_SUPPLIER"))))
                .andExpect(status().isForbidden())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.type").value("https://errors.ethicalsource.dev/forbidden"))
                .andExpect(jsonPath("$.status").value(403));
    }

    @Test
    void currentUserIsInjected() throws Exception {
        mvc.perform(get("/probe").with(jwt().jwt(j -> j.subject("u-9").claim("supplier_id", "SUP-001"))))
                .andExpect(status().isOk())
                .andExpect(content().string(org.hamcrest.Matchers.containsString("SUP-001")));
    }
}
