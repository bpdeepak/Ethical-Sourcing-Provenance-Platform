package com.ethicalsource.gateway;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import static com.github.tomakehurst.wiremock.client.WireMock.aResponse;
import static org.assertj.core.api.Assertions.assertThat;

import java.util.ArrayList;
import java.util.UUID;
import java.util.concurrent.Executors;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultMatcher;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

@SpringBootTest(properties = {
        "esp.ratelimit.authfail.burst=3", "esp.ratelimit.authfail.rate=1",
        // An hour per token: nothing refills during a run, however slow the runner is.
        "esp.ratelimit.authfail.period=1h",
        "esp.ratelimit.trusted-proxies=127.0.0.1"})
@AutoConfigureMockMvc
class GatewayAuthFailureIT {

    @DynamicPropertySource
    static void infra(DynamicPropertyRegistry registry) {
        GatewayTestInfra.register(registry);
    }

    @Autowired MockMvc mvc;

    @BeforeEach
    void stubUpstream() {
        GatewayTestInfra.SUPPLIER.resetAll();
        GatewayTestInfra.SUPPLIER.stubFor(com.github.tomakehurst.wiremock.client.WireMock.get("/api/suppliers/me")
                .willReturn(aResponse().withBody("{}")));
    }

    @Test
    void validUserFromSameIpIsNotBlockedWhileFailureBucketIsEmpty() throws Exception {
        var ip = freshIp();
        for (int i = 0; i < 3; i++) {
            mvc.perform(badToken(ip)).andExpect(status().isUnauthorized());
        }
        mvc.perform(badToken(ip)).andExpect(status().isTooManyRequests());

        var token = GatewayTestInfra.token("user-" + UUID.randomUUID());
        mvc.perform(get("/api/suppliers/me").header("X-Forwarded-For", ip)
                .header("Authorization", "Bearer " + token)).andExpect(status().isOk());
    }

    @Test
    void upstream401DoesNotSpendAuthFailureTokens() throws Exception {
        GatewayTestInfra.SUPPLIER.stubFor(com.github.tomakehurst.wiremock.client.WireMock.get("/api/suppliers/me")
                .willReturn(aResponse().withStatus(401)));
        var ip = freshIp();
        var token = GatewayTestInfra.token("user-" + UUID.randomUUID());

        for (int i = 0; i < 6; i++) {
            mvc.perform(get("/api/suppliers/me").header("X-Forwarded-For", ip)
                    .header("Authorization", "Bearer " + token)).andExpect(status().isUnauthorized());
        }

        // The bucket is untouched, so the first real failure from this IP is still a plain 401.
        mvc.perform(badToken(ip)).andExpect(status().isUnauthorized());
    }

    @Test
    void concurrentFailuresDoNotOvershootBurst() throws Exception {
        var ip = freshIp();
        var statuses = new ArrayList<java.util.concurrent.Future<Integer>>();
        try (var executor = Executors.newVirtualThreadPerTaskExecutor()) {
            for (int i = 0; i < 6; i++) {
                statuses.add(executor.submit(() -> mvc.perform(badToken(ip)).andReturn().getResponse().getStatus()));
            }
        }
        var codes = new ArrayList<Integer>();
        for (var f : statuses) {
            codes.add(f.get());
        }

        assertThat(codes.stream().filter(c -> c == 401).count()).isLessThanOrEqualTo(3);
        assertThat(codes.stream().filter(c -> c == 429).count()).isGreaterThanOrEqualTo(3);
    }

    @Test
    void invalidTokenFloodFromOneIpIs429() throws Exception {
        var ip = freshIp();
        for (int i = 0; i < 3; i++) {
            mvc.perform(badToken(ip)).andExpect(status().isUnauthorized());
        }

        mvc.perform(badToken(ip))
                .andExpect(status().isTooManyRequests())
                .andExpect(retryAfterIsAboutAnHour())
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

    // One token refills per hour, so the wait must be close to 3600s (the filter adds a second of rounding).
    private static ResultMatcher retryAfterIsAboutAnHour() {
        return result -> assertThat(Long.parseLong(result.getResponse().getHeaderValue("Retry-After").toString()))
                .isBetween(3_000L, 3_601L);
    }

    private static MockHttpServletRequestBuilder badToken(String ip) {
        return get("/api/suppliers/me").header("X-Forwarded-For", ip).header("Authorization", "Bearer not-a-jwt");
    }

    private static String freshIp() {
        var n = UUID.randomUUID().getMostSignificantBits();
        return "10." + (n & 0xff) + "." + ((n >> 8) & 0xff) + "." + ((n >> 16) & 0xff);
    }
}
