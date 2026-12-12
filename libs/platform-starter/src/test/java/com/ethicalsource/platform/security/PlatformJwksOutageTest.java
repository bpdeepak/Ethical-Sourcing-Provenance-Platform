package com.ethicalsource.platform.security;

import static org.assertj.core.api.Assertions.assertThat;

import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.JWSHeader;
import com.nimbusds.jose.crypto.RSASSASigner;
import com.nimbusds.jose.jwk.gen.RSAKeyGenerator;
import com.nimbusds.jwt.JWTClaimsSet;
import com.nimbusds.jwt.SignedJWT;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.util.Date;
import org.junit.jupiter.api.Test;
import org.springframework.boot.SpringBootConfiguration;
import org.springframework.boot.autoconfigure.EnableAutoConfiguration;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

/** Real HTTP against an unreachable JWKS endpoint: MockMvc would hide how the servlet container reports it. */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = {
        "esp.security.issuer=http://localhost:8180/realms/esp",
        "esp.security.jwk-set-uri=http://localhost:1/certs"})
class PlatformJwksOutageTest {

    @SpringBootConfiguration
    @EnableAutoConfiguration
    static class TestApp {
        @RestController
        static class Probe {
            @GetMapping("/probe")
            String probe() {
                return "ok";
            }
        }
    }

    @LocalServerPort
    int port;

    private HttpResponse<String> get(String authorization) throws Exception {
        var request = HttpRequest.newBuilder(URI.create("http://localhost:" + port + "/probe"));
        if (authorization != null) {
            request.header("Authorization", authorization);
        }
        return HttpClient.newHttpClient().send(request.build(), HttpResponse.BodyHandlers.ofString());
    }

    private static String validLookingToken() throws Exception {
        var claims = new JWTClaimsSet.Builder().subject("u-1").issuer("http://localhost:8180/realms/esp")
                .audience("esp-api").expirationTime(new Date(System.currentTimeMillis() + 3_600_000)).build();
        var jwt = new SignedJWT(new JWSHeader.Builder(JWSAlgorithm.RS256).keyID("k1").build(), claims);
        jwt.sign(new RSASSASigner(new RSAKeyGenerator(2048).keyID("k1").generate()));
        return jwt.serialize();
    }

    @Test
    void unreachableJwksGives503ProblemJson() throws Exception {
        var response = get("Bearer " + validLookingToken());

        assertThat(response.statusCode()).isEqualTo(503);
        assertThat(response.headers().firstValue("Content-Type").orElse("")).startsWith("application/problem+json");
        assertThat(response.body()).contains("https://errors.ethicalsource.dev/identity-provider-unavailable");
    }

    @Test
    void malformedTokenIsStill401() throws Exception {
        assertThat(get("Bearer not-a-jwt").statusCode()).isEqualTo(401);
    }

    @Test
    void missingTokenIsStill401() throws Exception {
        assertThat(get(null).statusCode()).isEqualTo(401);
    }
}
