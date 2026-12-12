package com.ethicalsource.gateway;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;

@SpringBootTest(properties = {
        "esp.ratelimit.authfail.burst=3", "esp.ratelimit.authfail.rate=1", "esp.ratelimit.authfail.period=1h",
        "esp.ratelimit.trusted-proxies=127.0.0.1"})
@AutoConfigureMockMvc
class GatewayJwksOutageIT {

    @DynamicPropertySource
    static void infra(DynamicPropertyRegistry registry) {
        GatewayTestInfra.register(registry);
        registry.add("esp.security.jwk-set-uri", () -> "http://localhost:1/certs");
    }

    @Autowired MockMvc mvc;

    @Test
    void keycloakOutageIs503AndDoesNotSpendAuthFailureTokens() throws Exception {
        var ip = "10.7." + (UUID.randomUUID().getMostSignificantBits() & 0xff) + ".1";
        var token = GatewayTestInfra.token("user-" + UUID.randomUUID());

        for (int i = 0; i < 6; i++) {
            mvc.perform(get("/api/suppliers/me").header("X-Forwarded-For", ip)
                            .header("Authorization", "Bearer " + token))
                    .andExpect(status().isServiceUnavailable())
                    .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                    .andExpect(jsonPath("$.type").value("https://errors.ethicalsource.dev/identity-provider-unavailable"));
        }

        // Burst is 3: had the 503s been counted, this garbage token would already be a 429.
        mvc.perform(get("/api/suppliers/me").header("X-Forwarded-For", ip)
                .header("Authorization", "Bearer not-a-jwt")).andExpect(status().isUnauthorized());
    }
}
