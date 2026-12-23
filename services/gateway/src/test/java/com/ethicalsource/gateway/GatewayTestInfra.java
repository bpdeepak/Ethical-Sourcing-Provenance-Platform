package com.ethicalsource.gateway;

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
import java.io.IOException;
import java.net.ServerSocket;
import java.util.Date;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.utility.DockerImageName;

/** Process-wide fakes shared by the gateway ITs: Redis, a JWKS endpoint and a stand-in supplier service. */
final class GatewayTestInfra {

    static final String ISSUER = "http://localhost:8180/realms/esp";

    static final GenericContainer<?> REDIS =
            new GenericContainer<>(DockerImageName.parse("redis:8-alpine")).withExposedPorts(6379);
    static final WireMockServer JWKS = new WireMockServer(WireMockConfiguration.options().dynamicPort());
    // Fixed port so a test can stop the upstream and bring it back at the same address.
    static final WireMockServer SUPPLIER = new WireMockServer(WireMockConfiguration.options().port(freePort()));
    static final WireMockServer PROVENANCE = new WireMockServer(WireMockConfiguration.options().port(freePort()));
    static final WireMockServer COMPLIANCE = new WireMockServer(WireMockConfiguration.options().port(freePort()));
    static final WireMockServer NOTIFICATION = new WireMockServer(WireMockConfiguration.options().port(freePort()));
    private static final RSAKey KEY = generateKey();

    static {
        REDIS.start();
        JWKS.start();
        SUPPLIER.start();
        PROVENANCE.start();
        COMPLIANCE.start();
        NOTIFICATION.start();
        JWKS.stubFor(WireMock.get("/certs").willReturn(WireMock.aResponse()
                .withHeader("Content-Type", "application/json")
                .withBody(new JWKSet(KEY.toPublicJWK()).toString())));
    }

    private GatewayTestInfra() {}

    static void register(DynamicPropertyRegistry registry) {
        registry.add("spring.data.redis.host", REDIS::getHost);
        registry.add("spring.data.redis.port", () -> REDIS.getMappedPort(6379));
        registry.add("esp.security.issuer", () -> ISSUER);
        registry.add("esp.security.jwk-set-uri", () -> JWKS.baseUrl() + "/certs");
        registry.add("esp.routes.supplier-url", SUPPLIER::baseUrl);
        registry.add("esp.routes.provenance-url", PROVENANCE::baseUrl);
        registry.add("esp.routes.compliance-url", COMPLIANCE::baseUrl);
        registry.add("esp.routes.notification-url", NOTIFICATION::baseUrl);
        registry.add("ESP_OTEL_ENABLED", () -> "false");
    }

    static String token(String subject) {
        return token(subject, new Date(System.currentTimeMillis() + 3_600_000));
    }

    static String token(String subject, Date expiresAt) {
        var claims = new JWTClaimsSet.Builder().issuer(ISSUER).audience("esp-api").subject(subject)
                .expirationTime(expiresAt).build();
        try {
            var jwt = new SignedJWT(new JWSHeader.Builder(JWSAlgorithm.RS256).keyID("k1").build(), claims);
            jwt.sign(new RSASSASigner(KEY));
            return jwt.serialize();
        } catch (JOSEException e) {
            throw new IllegalStateException(e);
        }
    }

    private static RSAKey generateKey() {
        try {
            return new RSAKeyGenerator(2048).keyID("k1").generate();
        } catch (JOSEException e) {
            throw new IllegalStateException(e);
        }
    }

    private static int freePort() {
        try (var socket = new ServerSocket(0)) {
            return socket.getLocalPort();
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
    }
}
