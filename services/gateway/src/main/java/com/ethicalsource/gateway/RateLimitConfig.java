package com.ethicalsource.gateway;

import io.github.bucket4j.distributed.ExpirationAfterWriteStrategy;
import io.github.bucket4j.distributed.proxy.ProxyManager;
import io.github.bucket4j.redis.lettuce.cas.LettuceBasedProxyManager;
import io.lettuce.core.RedisClient;
import io.lettuce.core.RedisURI;
import io.lettuce.core.codec.ByteArrayCodec;
import io.lettuce.core.codec.RedisCodec;
import io.lettuce.core.codec.StringCodec;
import java.time.Duration;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Supplier;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.web.servlet.FilterRegistrationBean;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration
@EnableConfigurationProperties(RateLimitProperties.class)
class RateLimitConfig {

    // Spring Security's chain sits at -100; the limiter must run after it to see the JWT.
    private static final int AFTER_SECURITY = 0;
    private static final int BEFORE_SECURITY = -200;

    @Bean
    RedisClient redisClient(@Value("${spring.data.redis.host:localhost}") String host,
            @Value("${spring.data.redis.port:6379}") int port) {
        return RedisClient.create(RedisURI.builder().withHost(host).withPort(port)
                .withTimeout(Duration.ofSeconds(1)).build());
    }

    // Connects on first use, so the gateway boots (and stays healthy) while Redis is down.
    @Bean
    Supplier<ProxyManager<String>> rateLimitProxyManager(RedisClient client) {
        var holder = new AtomicReference<ProxyManager<String>>();
        return () -> {
            var existing = holder.get();
            if (existing != null) {
                return existing;
            }
            var connection = client.connect(RedisCodec.of(StringCodec.UTF8, ByteArrayCodec.INSTANCE));
            ProxyManager<String> created = LettuceBasedProxyManager.builderFor(connection)
                    .withExpirationStrategy(ExpirationAfterWriteStrategy
                            .basedOnTimeForRefillingBucketUpToMax(Duration.ofMinutes(1)))
                    .build();
            return holder.compareAndSet(null, created) ? created : holder.get();
        };
    }

    @Bean
    FilterRegistrationBean<RateLimitFilter> rateLimitFilter(Supplier<ProxyManager<String>> proxyManager,
            RateLimitProperties props) {
        var registration = new FilterRegistrationBean<>(
                new RateLimitFilter(proxyManager, props, new ClientKeyResolver(props.trustedProxies())));
        registration.setOrder(AFTER_SECURITY);
        return registration;
    }

    @Bean
    FilterRegistrationBean<RequestIdFilter> requestIdFilter() {
        var registration = new FilterRegistrationBean<>(new RequestIdFilter());
        registration.setOrder(BEFORE_SECURITY);
        return registration;
    }
}
