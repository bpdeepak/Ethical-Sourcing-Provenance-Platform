package com.ethicalsource.gateway;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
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
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

@SpringBootTest(properties = {
        "esp.ratelimit.authfail.burst=3", "esp.ratelimit.authfail.rate=1",
        "esp.ratelimit.trusted-proxies=127.0.0.1"})
@AutoConfigureMockMvc
class GatewayAuthFailureIT {

    @DynamicPropertySource
    static void infra(DynamicPropertyRegistry registry) {
        GatewayTestInfra.register(registry);
    }

    @Autowired MockMvc mvc;

    @Test
    void invalidTokenFloodFromOneIpIs429() throws Exception {
        var ip = freshIp();
        for (int i = 0; i < 3; i++) {
            mvc.perform(badToken(ip)).andExpect(status().isUnauthorized());
        }

        mvc.perform(badToken(ip))
                .andExpect(status().isTooManyRequests())
                .andExpect(header().exists("Retry-After"))
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.type").value("https://errors.ethicalsource.dev/rate-limit-exceeded"))
                .andExpect(header().exists("X-Request-Id"));
    }

    @Test
    void missingTokenFloodIsLimitedToo() throws Exception {
        var ip = freshIp();
        for (int i = 0; i < 3; i++) {
            mvc.perform(get("/api/suppliers/me").header("X-Forwarded-For", ip)).andExpect(status().isUnauthorized());
        }

        mvc.perform(get("/api/suppliers/me").header("X-Forwarded-For", ip)).andExpect(status().isTooManyRequests());
    }

    @Test
    void authFailuresFromOneIpDontAffectAnotherIp() throws Exception {
        var noisy = freshIp();
        var quiet = freshIp();
        for (int i = 0; i < 3; i++) {
            mvc.perform(badToken(noisy)).andExpect(status().isUnauthorized());
        }
        mvc.perform(badToken(noisy)).andExpect(status().isTooManyRequests());

        mvc.perform(badToken(quiet)).andExpect(status().isUnauthorized());
    }

    @Test
    void successfulRequestsDoNotSpendAuthFailureTokens() throws Exception {
        var ip = freshIp();
        var token = GatewayTestInfra.token("user-" + UUID.randomUUID());
        // Public paths answer 404 (no route) without any 401, so the failure bucket stays full.
        for (int i = 0; i < 5; i++) {
            mvc.perform(get("/api/public/x").header("X-Forwarded-For", ip)).andExpect(status().isNotFound());
        }
        mvc.perform(get("/api/suppliers/me").header("X-Forwarded-For", ip)
                .header("Authorization", "Bearer " + token)).andExpect(status().is(org.hamcrest.Matchers.not(429)));
    }

    private static MockHttpServletRequestBuilder badToken(String ip) {
        return get("/api/suppliers/me").header("X-Forwarded-For", ip).header("Authorization", "Bearer not-a-jwt");
    }

    private static String freshIp() {
        var n = UUID.randomUUID().getMostSignificantBits();
        return "10." + (n & 0xff) + "." + ((n >> 8) & 0xff) + "." + ((n >> 16) & 0xff);
    }
}
