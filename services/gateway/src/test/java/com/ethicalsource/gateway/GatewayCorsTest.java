package com.ethicalsource.gateway;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.options;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.test.web.servlet.MockMvc;

/** Needs no Redis or upstream: the rate limiter is never reached for preflights. */
@SpringBootTest(properties = {
        "esp.cors.allowed-origins=http://localhost:5173,https://app.example.com",
        "esp.security.issuer=http://localhost:8180/realms/esp",
        "esp.security.jwk-set-uri=http://localhost:1/certs",
        "spring.data.redis.port=1",
        "ESP_OTEL_ENABLED=false"})
@AutoConfigureMockMvc
class GatewayCorsTest {

    @Autowired MockMvc mvc;

    @Test
    void preflightFromAllowedOriginSucceeds() throws Exception {
        mvc.perform(options("/api/suppliers/me").header("Origin", "https://app.example.com")
                        .header("Access-Control-Request-Method", "GET")
                        .header("Access-Control-Request-Headers", "authorization,x-request-id"))
                .andExpect(status().isOk())
                .andExpect(header().string("Access-Control-Allow-Origin", "https://app.example.com"))
                .andExpect(header().exists("Access-Control-Allow-Methods"));
    }

    @Test
    void preflightFromOtherOriginIsRejected() throws Exception {
        mvc.perform(options("/api/suppliers/me").header("Origin", "http://evil.example")
                        .header("Access-Control-Request-Method", "GET"))
                .andExpect(status().isForbidden());
    }
}
