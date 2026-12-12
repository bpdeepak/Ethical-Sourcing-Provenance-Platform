package com.ethicalsource.platform.security;

import static com.github.tomakehurst.wiremock.client.WireMock.aResponse;
import static com.github.tomakehurst.wiremock.client.WireMock.get;
import static com.github.tomakehurst.wiremock.client.WireMock.urlEqualTo;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.github.tomakehurst.wiremock.WireMockServer;
import com.github.tomakehurst.wiremock.core.WireMockConfiguration;
import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.JWSHeader;
import com.nimbusds.jose.crypto.RSASSASigner;
import com.nimbusds.jose.jwk.JWKSet;
import com.nimbusds.jose.jwk.RSAKey;
import com.nimbusds.jose.jwk.gen.RSAKeyGenerator;
import com.nimbusds.jwt.JWTClaimsSet;
import com.nimbusds.jwt.SignedJWT;
import java.net.URI;
import java.util.Date;
import java.util.List;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.jwt.JwtValidationException;

class PlatformJwtDecodersTest {

    private static final String ISSUER = "http://localhost:8180/realms/esp";

    private static RSAKey key;
    private static WireMockServer jwks;
    private static JwtDecoder decoder;

    @BeforeAll
    static void start() throws Exception {
        key = new RSAKeyGenerator(2048).keyID("k1").generate();
        jwks = new WireMockServer(WireMockConfiguration.options().dynamicPort());
        jwks.start();
        jwks.stubFor(get(urlEqualTo("/certs")).willReturn(aResponse()
                .withHeader("Content-Type", "application/json")
                .withBody(new JWKSet(key.toPublicJWK()).toString())));
        var props = new PlatformSecurityProperties(
                URI.create(ISSUER), URI.create(jwks.baseUrl() + "/certs"), null, List.of(), null, null);
        decoder = PlatformJwtDecoders.create(props);
    }

    @AfterAll
    static void stop() {
        jwks.stop();
    }

    private static String token(String issuer, List<String> audience, Date expiry) throws Exception {
        return token("u-1", issuer, audience, expiry);
    }

    private static String token(String subject, String issuer, List<String> audience, Date expiry)
            throws Exception {
        var claims = new JWTClaimsSet.Builder().subject(subject).issuer(issuer).expirationTime(expiry);
        if (audience != null) {
            claims.audience(audience);
        }
        var jwt = new SignedJWT(new JWSHeader.Builder(JWSAlgorithm.RS256).keyID("k1").build(), claims.build());
        jwt.sign(new RSASSASigner(key));
        return jwt.serialize();
    }

    private static Date inOneHour() {
        return new Date(System.currentTimeMillis() + 3_600_000);
    }

    @Test
    void acceptsTokenWithExpectedIssuerAndAudience() throws Exception {
        var jwt = decoder.decode(token(ISSUER, List.of("esp-api"), inOneHour()));

        assertThat(jwt.getSubject()).isEqualTo("u-1");
    }

    @Test
    void rejectsWrongIssuer() throws Exception {
        var t = token("http://evil/realms/esp", List.of("esp-api"), inOneHour());

        assertThatThrownBy(() -> decoder.decode(t)).isInstanceOf(JwtValidationException.class);
    }

    @Test
    void rejectsMissingAudience() throws Exception {
        var t = token(ISSUER, null, inOneHour());

        assertThatThrownBy(() -> decoder.decode(t)).isInstanceOf(JwtValidationException.class);
    }

    @Test
    void rejectsExpiredToken() throws Exception {
        var t = token(ISSUER, List.of("esp-api"), new Date(System.currentTimeMillis() - 3_600_000));

        assertThatThrownBy(() -> decoder.decode(t)).isInstanceOf(JwtValidationException.class);
    }

    @Test
    void rejectsTokenWithoutSubject() throws Exception {
        var t = token(null, ISSUER, List.of("esp-api"), inOneHour());

        assertThatThrownBy(() -> decoder.decode(t)).isInstanceOf(JwtValidationException.class);
    }

    @Test
    void failsFastWithPropertyNameWhenIssuerIsMissing() {
        var props = new PlatformSecurityProperties(null, URI.create("http://localhost:1/certs"), null, List.of(), null, null);

        assertThatThrownBy(() -> PlatformJwtDecoders.create(props))
                .isInstanceOf(IllegalStateException.class).hasMessageContaining("esp.security.issuer");
    }

    @Test
    void failsFastWithPropertyNameWhenJwkSetUriIsMissing() {
        var props = new PlatformSecurityProperties(URI.create(ISSUER), null, null, List.of(), null, null);

        assertThatThrownBy(() -> PlatformJwtDecoders.create(props))
                .isInstanceOf(IllegalStateException.class).hasMessageContaining("esp.security.jwk-set-uri");
    }

    @Test
    void slowJwksEndpointIsCutOffByTheReadTimeout() throws Exception {
        var slow = new WireMockServer(WireMockConfiguration.options().dynamicPort());
        slow.start();
        try {
            slow.stubFor(get(urlEqualTo("/certs")).willReturn(aResponse().withFixedDelay(5_000).withBody("{}")));
            var props = new PlatformSecurityProperties(URI.create(ISSUER), URI.create(slow.baseUrl() + "/certs"), null,
                    List.of(), null, java.time.Duration.ofMillis(300));
            var t = token(ISSUER, List.of("esp-api"), inOneHour());
            var started = System.nanoTime();

            assertThatThrownBy(() -> PlatformJwtDecoders.create(props).decode(t))
                    .isNotInstanceOf(org.springframework.security.oauth2.jwt.BadJwtException.class);
            assertThat(java.time.Duration.ofNanos(System.nanoTime() - started)).isLessThan(java.time.Duration.ofSeconds(3));
        } finally {
            slow.stop();
        }
    }
}
