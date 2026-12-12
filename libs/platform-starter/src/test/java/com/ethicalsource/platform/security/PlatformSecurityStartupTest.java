package com.ethicalsource.platform.security;

import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.Test;
import org.springframework.boot.SpringBootConfiguration;
import org.springframework.boot.WebApplicationType;
import org.springframework.boot.autoconfigure.EnableAutoConfiguration;
import org.springframework.boot.builder.SpringApplicationBuilder;

class PlatformSecurityStartupTest {

    @SpringBootConfiguration
    @EnableAutoConfiguration
    static class App {}

    private static SpringApplicationBuilder app(String... properties) {
        return new SpringApplicationBuilder(App.class).web(WebApplicationType.SERVLET)
                .properties("server.port=0", "ESP_OTEL_ENABLED=false").properties(properties);
    }

    @Test
    void missingIssuerFailsStartupNamingTheProperty() {
        assertThatThrownBy(() -> app("esp.security.jwk-set-uri=http://localhost:1/certs").run())
                .hasStackTraceContaining("esp.security.issuer");
    }

    @Test
    void missingJwkSetUriFailsStartupNamingTheProperty() {
        assertThatThrownBy(() -> app("esp.security.issuer=http://localhost:8180/realms/esp").run())
                .hasStackTraceContaining("esp.security.jwk-set-uri");
    }
}
