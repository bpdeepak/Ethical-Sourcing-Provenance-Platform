package com.ethicalsource.gateway;

import java.time.Duration;
import java.util.List;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.ConstructorBinding;

/** Rate is tokens refilled per period (default one second); burst is the bucket size. */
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

    public record Limit(long rate, long burst, Duration period) {

        // Tests stretch the period so no token refills within a run; production keeps one second.
        @ConstructorBinding
        public Limit {
            period = period == null ? Duration.ofSeconds(1) : period;
        }

        public Limit(long rate, long burst) {
            this(rate, burst, null);
        }
    }
}
