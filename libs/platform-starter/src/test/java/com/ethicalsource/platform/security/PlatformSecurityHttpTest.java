package com.ethicalsource.platform.security;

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
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.SpringBootConfiguration;
import org.springframework.boot.autoconfigure.EnableAutoConfiguration;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

@SpringBootTest(properties = {
        "esp.security.issuer=http://localhost:8180/realms/esp",
        "esp.security.public-paths=/public/**"})
@AutoConfigureMockMvc
class PlatformSecurityHttpTest {

    private static final String ISSUER = "http://localhost:8180/realms/esp";

    @SpringBootConfiguration
    @EnableAutoConfiguration
    static class TestApp {
        @RestController
        static class Probe {
            @GetMapping("/probe")
            String probe(CurrentUser user) {
                return user.userId();
            }

            @GetMapping("/whoami")
            java.util.Map<String, Object> whoami(CurrentUser user) {
                return java.util.Map.of("roles", user.roles(), "supplierId", String.valueOf(user.supplierId()));
            }

            @GetMapping("/public/ping")
            String ping() {
                return "pong";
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

    private static String token(String audience, java.util.function.Consumer<JWTClaimsSet.Builder> extra)
            throws JOSEException {
        var claims = new JWTClaimsSet.Builder().subject("u-1").issuer(ISSUER).audience(audience)
                .expirationTime(new Date(System.currentTimeMillis() + 3_600_000));
        extra.accept(claims);
        var jwt = new SignedJWT(new JWSHeader.Builder(JWSAlgorithm.RS256).keyID("k1").build(), claims.build());
        jwt.sign(new RSASSASigner(KEY));
        return "Bearer " + jwt.serialize();
    }

    @Test
    void wrongAudienceIs401() throws Exception {
        mvc.perform(get("/probe").header("Authorization", token("other-api", c -> {})))
                .andExpect(status().isUnauthorized())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON));
    }

    @Test
    void publicPathNeedsNoToken() throws Exception {
        mvc.perform(get("/public/ping")).andExpect(status().isOk());
    }

    @Test
    void malformedRealmAccessIsIgnored() throws Exception {
        mvc.perform(get("/whoami").header("Authorization", token("esp-api", c -> c.claim("realm_access", "x"))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.roles").isEmpty());
    }

    @Test
    void numericSupplierIdIsStringified() throws Exception {
        mvc.perform(get("/whoami").header("Authorization", token("esp-api", c -> c.claim("supplier_id", 42))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.supplierId").value("42"));
    }
}
