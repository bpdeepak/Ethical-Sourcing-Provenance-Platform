package com.ethicalsource.gateway;

import static com.github.tomakehurst.wiremock.client.WireMock.aResponse;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.UUID;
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
        "esp.ratelimit.authenticated.burst=3", "esp.ratelimit.authenticated.rate=1",
        "esp.ratelimit.anonymous.burst=2", "esp.ratelimit.anonymous.rate=1",
        // An hour per token: nothing refills during a run, however slow the runner is.
        "esp.ratelimit.authenticated.period=1h", "esp.ratelimit.anonymous.period=1h",
        // The MockMvc peer is 127.0.0.1, so trusting it lets tests act as different clients.
        "esp.ratelimit.trusted-proxies=127.0.0.1"})
@AutoConfigureMockMvc
class GatewayRateLimitIT {

    @DynamicPropertySource
    static void infra(DynamicPropertyRegistry registry) {
        GatewayTestInfra.register(registry);
    }

    @Autowired MockMvc mvc;

    @BeforeEach
    void stubUpstream() {
        GatewayTestInfra.SUPPLIER.stubFor(com.github.tomakehurst.wiremock.client.WireMock.get("/api/suppliers/me").willReturn(aResponse().withBody("{}")));
    }

    @Test
    void fourthRequestFromSameUserIs429WithRetryAfter() throws Exception {
        var token = GatewayTestInfra.token("user-" + UUID.randomUUID());
        for (int i = 0; i < 3; i++) {
            mvc.perform(me(token)).andExpect(status().isOk());
        }

        mvc.perform(me(token))
                .andExpect(status().isTooManyRequests())
                .andExpect(retryAfterIsAboutAnHour())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.type").value("https://errors.ethicalsource.dev/rate-limit-exceeded"))
                .andExpect(header().exists("X-Request-Id"));
    }

    @Test
    void differentUsersHaveSeparateBuckets() throws Exception {
        var first = GatewayTestInfra.token("user-" + UUID.randomUUID());
        var second = GatewayTestInfra.token("user-" + UUID.randomUUID());
        for (int i = 0; i < 3; i++) {
            mvc.perform(me(first)).andExpect(status().isOk());
        }
        mvc.perform(me(first)).andExpect(status().isTooManyRequests());

        mvc.perform(me(second)).andExpect(status().isOk());
    }

    @Test
    void anonymousClientsAreKeyedByIp() throws Exception {
        var suffix = UUID.randomUUID().hashCode() & 0xff;
        var ipA = "10.1." + suffix + ".1";
        var ipB = "10.1." + suffix + ".2";
        for (int i = 0; i < 2; i++) {
            mvc.perform(get("/api/public/x").header("X-Forwarded-For", ipA)).andExpect(status().isNotFound());
        }
        mvc.perform(get("/api/public/x").header("X-Forwarded-For", ipA)).andExpect(status().isTooManyRequests());

        mvc.perform(get("/api/public/x").header("X-Forwarded-For", ipB)).andExpect(status().isNotFound());
    }

    @Test
    void clientCannotSpoofForwardedForThroughUntrustedPeer() throws Exception {
        var suffix = UUID.randomUUID().hashCode() & 0xff;
        // Peer 192.0.2.7 is not a trusted proxy, so its X-Forwarded-For is ignored and one bucket applies.
        for (int i = 0; i < 2; i++) {
            mvc.perform(get("/api/public/x").with(r -> {
                r.setRemoteAddr("192.0.2." + suffix);
                return r;
            }).header("X-Forwarded-For", "10.9.9." + i)).andExpect(status().isNotFound());
        }

        mvc.perform(get("/api/public/x").with(r -> {
            r.setRemoteAddr("192.0.2." + suffix);
            return r;
        }).header("X-Forwarded-For", "10.9.9.99")).andExpect(status().isTooManyRequests());
    }

    // One token refills per hour, so the wait must be close to 3600s (the filter adds a second of rounding).
    private static ResultMatcher retryAfterIsAboutAnHour() {
        return result -> assertThat(Long.parseLong(result.getResponse().getHeaderValue("Retry-After").toString()))
                .isBetween(3_000L, 3_601L);
    }

    private static MockHttpServletRequestBuilder me(String token) {
        return get("/api/suppliers/me").header("Authorization", "Bearer " + token);
    }
}
