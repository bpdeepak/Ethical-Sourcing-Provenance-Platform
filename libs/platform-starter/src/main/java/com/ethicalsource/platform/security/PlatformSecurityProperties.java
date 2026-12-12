package com.ethicalsource.platform.security;

import java.net.URI;
import java.time.Duration;
import java.util.List;
import org.springframework.boot.context.properties.ConfigurationProperties;

/** Issuer is the public URL in tokens; jwkSetUri is the internal address keys are fetched from (bounded by the timeouts). */
@ConfigurationProperties("esp.security")
public record PlatformSecurityProperties(URI issuer, URI jwkSetUri, String audience, List<String> publicPaths,
        Duration jwksConnectTimeout, Duration jwksReadTimeout) {

    public PlatformSecurityProperties {
        audience = (audience == null || audience.isBlank()) ? "esp-api" : audience;
        publicPaths = publicPaths == null ? List.of() : List.copyOf(publicPaths);
        jwksConnectTimeout = jwksConnectTimeout == null ? Duration.ofSeconds(2) : jwksConnectTimeout;
        jwksReadTimeout = jwksReadTimeout == null ? Duration.ofSeconds(2) : jwksReadTimeout;
    }
}
