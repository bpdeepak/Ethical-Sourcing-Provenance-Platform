package com.ethicalsource.gateway;

import static com.github.tomakehurst.wiremock.client.WireMock.aResponse;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.github.tomakehurst.wiremock.client.WireMock;
import io.micrometer.core.instrument.MeterRegistry;
import java.io.IOException;
import java.net.ServerSocket;
import java.time.Duration;
import java.util.UUID;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;

/** Redis accepts TCP connections but never answers: the worst case for a request thread. */
@SpringBootTest
@AutoConfigureMockMvc
class GatewayRedisDownIT {

    // Never accept()ed: the kernel completes the handshake, then nothing responds.
    private static final ServerSocket BLACK_HOLE = blackHole();

    @DynamicPropertySource
    static void infra(DynamicPropertyRegistry registry) {
        GatewayTestInfra.register(registry);
        registry.add("spring.data.redis.host", () -> "127.0.0.1");
        registry.add("spring.data.redis.port", BLACK_HOLE::getLocalPort);
    }

    @AfterAll
    static void closeBlackHole() throws IOException {
        BLACK_HOLE.close();
    }

    @Autowired MockMvc mvc;
    @Autowired MeterRegistry meters;

    @Test
    void requestsStillSucceedQuicklyAndAreCounted() throws Exception {
        GatewayTestInfra.SUPPLIER.stubFor(WireMock.get("/api/suppliers/me")
                .willReturn(aResponse().withBody("{}")));
        var token = GatewayTestInfra.token("user-" + UUID.randomUUID());
        // Warm up JWKS fetch and the proxy path so timings below reflect only the limiter.
        mvc.perform(get("/api/suppliers/me").header("Authorization", "Bearer " + token));
        var before = meters.counter("esp.ratelimit.failopen").count();

        for (int i = 0; i < 5; i++) {
            var started = System.nanoTime();
            mvc.perform(get("/api/suppliers/me").header("Authorization", "Bearer " + token))
                    .andExpect(status().isOk());
            assertThat(Duration.ofNanos(System.nanoTime() - started)).isLessThan(Duration.ofMillis(1500));
        }

        assertThat(meters.counter("esp.ratelimit.failopen").count()).isGreaterThan(before);
    }

    private static ServerSocket blackHole() {
        try {
            return new ServerSocket(0, 1, java.net.InetAddress.getLoopbackAddress());
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
    }
}
