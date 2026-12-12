package com.ethicalsource.gateway;

import java.time.Duration;
import java.util.List;
import org.springframework.boot.context.properties.ConfigurationProperties;

/** Rates are tokens refilled per second; burst is the bucket size. */
@ConfigurationProperties("esp.ratelimit")
public record RateLimitProperties(Limit authenticated, Limit anonymous, Limit authfail, List<String> trustedProxies,
        Duration redisCooldown) {

    public RateLimitProperties {
        authenticated = authenticated == null ? new Limit(50, 100) : authenticated;
        anonymous = anonymous == null ? new Limit(10, 20) : anonymous;
        authfail = authfail == null ? new Limit(10, 20) : authfail;
        trustedProxies = trustedProxies == null ? List.of() : List.copyOf(trustedProxies);
        redisCooldown = redisCooldown == null ? Duration.ofSeconds(5) : redisCooldown;
    }

    public record Limit(long rate, long burst) {}
}
