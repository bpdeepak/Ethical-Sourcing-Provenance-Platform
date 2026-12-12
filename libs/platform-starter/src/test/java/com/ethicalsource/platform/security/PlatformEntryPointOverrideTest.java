package com.ethicalsource.platform.security;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.SpringBootConfiguration;
import org.springframework.boot.autoconfigure.EnableAutoConfiguration;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Bean;
import org.springframework.security.web.AuthenticationEntryPoint;
import org.springframework.test.web.servlet.MockMvc;

@SpringBootTest(properties = {"esp.security.issuer=http://localhost:8180/realms/esp",
        "esp.security.jwk-set-uri=http://localhost:1/certs"})
@AutoConfigureMockMvc
class PlatformEntryPointOverrideTest {

    @SpringBootConfiguration
    @EnableAutoConfiguration
    static class TestApp {
        @Bean
        AuthenticationEntryPoint customEntryPoint() {
            return (request, response, ex) -> {
                response.setStatus(401);
                response.setHeader("X-Custom-Entry-Point", "yes");
            };
        }
    }

    @Autowired
    MockMvc mvc;

    @Test
    void servicesCanReplaceTheEntryPointWithABean() throws Exception {
        mvc.perform(get("/probe")).andExpect(status().isUnauthorized())
                .andExpect(header().string("X-Custom-Entry-Point", "yes"));
        mvc.perform(get("/probe").header("Authorization", "Bearer garbage")).andExpect(status().isUnauthorized())
                .andExpect(header().string("X-Custom-Entry-Point", "yes"));
    }
}
