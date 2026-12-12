package com.ethicalsource.gateway;

import com.ethicalsource.platform.security.ProblemAuthenticationEntryPoint;
import io.lettuce.core.ClientOptions;
import io.lettuce.core.RedisClient;
import io.lettuce.core.RedisURI;
import io.lettuce.core.SocketOptions;
import io.micrometer.core.instrument.MeterRegistry;
import java.time.Duration;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.web.servlet.FilterRegistrationBean;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.security.web.AuthenticationEntryPoint;

@Configuration
@EnableConfigurationProperties(RateLimitProperties.class)
class RateLimitConfig {

    // Spring Security's chain sits at -100; the per-caller limit must run after it to see the JWT.
    private static final int REQUEST_ID = -200;
    private static final int AFTER_SECURITY = 0;

    @Bean
    RedisClient redisClient(@Value("${spring.data.redis.host:localhost}") String host,
            @Value("${spring.data.redis.port:6379}") int port) {
        var client = RedisClient.create(RedisURI.builder().withHost(host).withPort(port)
                .withTimeout(Duration.ofSeconds(1)).build());
        // Short connect timeout and no command queueing keep a dead Redis from stalling request threads.
        client.setOptions(ClientOptions.builder()
                .socketOptions(SocketOptions.builder().connectTimeout(Duration.ofMillis(500)).build())
                .disconnectedBehavior(ClientOptions.DisconnectedBehavior.REJECT_COMMANDS)
                .build());
        return client;
    }

    @Bean
    RedisBuckets redisBuckets(RedisClient client, RateLimitProperties props, MeterRegistry registry) {
        return new RedisBuckets(client, props.redisCooldown(), registry);
    }

    // Replaces the starter's entry point so gateway-side authentication failures are counted per client IP.
    @Bean
    AuthenticationEntryPoint authFailureEntryPoint(RedisBuckets buckets, RateLimitProperties props) {
        return new AuthFailureEntryPoint(new ProblemAuthenticationEntryPoint(), buckets, props.authfail(),
                new ClientKeyResolver(props.trustedProxies()));
    }

    @Bean
    FilterRegistrationBean<RateLimitFilter> rateLimitFilter(RedisBuckets buckets, RateLimitProperties props) {
        var registration = new FilterRegistrationBean<>(
                new RateLimitFilter(buckets, props, new ClientKeyResolver(props.trustedProxies())));
        registration.setOrder(AFTER_SECURITY);
        return registration;
    }

    @Bean
    FilterRegistrationBean<RequestIdFilter> requestIdFilter() {
        var registration = new FilterRegistrationBean<>(new RequestIdFilter());
        registration.setOrder(REQUEST_ID);
        return registration;
    }
}
