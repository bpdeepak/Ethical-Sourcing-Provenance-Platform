package com.ethicalsource.gateway;

import io.github.bucket4j.Bandwidth;
import io.github.bucket4j.BucketConfiguration;
import io.github.bucket4j.ConsumptionProbe;
import io.github.bucket4j.EstimationProbe;
import io.github.bucket4j.distributed.ExpirationAfterWriteStrategy;
import io.github.bucket4j.distributed.proxy.ProxyManager;
import io.github.bucket4j.redis.lettuce.cas.LettuceBasedProxyManager;
import io.lettuce.core.RedisClient;
import io.lettuce.core.api.StatefulRedisConnection;
import io.lettuce.core.codec.ByteArrayCodec;
import io.lettuce.core.codec.RedisCodec;
import io.lettuce.core.codec.StringCodec;
import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import java.time.Duration;
import java.util.Optional;
import java.util.function.Function;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Redis-backed token buckets that fail open: after an error, Redis is skipped for a cooldown so a dead
 * Redis costs one slow call per interval, not one per request.
 */
class RedisBuckets implements AutoCloseable {

    private static final Logger log = LoggerFactory.getLogger(RedisBuckets.class);
    private static final long LOG_INTERVAL_NANOS = Duration.ofSeconds(30).toNanos();

    private final RedisClient client;
    private final long cooldownNanos;
    private final Counter failOpen;

    private StatefulRedisConnection<String, byte[]> connection;
    private volatile ProxyManager<String> manager;
    private volatile long skipUntil;
    private volatile boolean skipping;
    private volatile long lastLog;
    private volatile boolean logged;

    RedisBuckets(RedisClient client, Duration cooldown, MeterRegistry registry) {
        this.client = client;
        this.cooldownNanos = cooldown.toNanos();
        this.failOpen = Counter.builder("esp.ratelimit.failopen")
                .description("Requests let through because the rate limit store was unavailable")
                .register(registry);
    }

    Optional<ConsumptionProbe> consume(String key, RateLimitProperties.Limit limit) {
        return call(m -> m.builder().build(key, config(limit)).tryConsumeAndReturnRemaining(1));
    }

    /** Looks at the bucket without taking a token. */
    Optional<EstimationProbe> estimate(String key, RateLimitProperties.Limit limit) {
        return call(m -> m.builder().build(key, config(limit)).estimateAbilityToConsume(1));
    }

    private <T> Optional<T> call(Function<ProxyManager<String>, T> operation) {
        if (skipping && System.nanoTime() - skipUntil < 0) {
            failOpen.increment();
            return Optional.empty();
        }
        try {
            return Optional.of(operation.apply(manager()));
        } catch (RuntimeException e) {
            trip(e);
            failOpen.increment();
            return Optional.empty();
        }
    }

    private ProxyManager<String> manager() {
        var current = manager;
        if (current != null) {
            return current;
        }
        synchronized (this) {
            if (manager == null) {
                connection = client.connect(RedisCodec.of(StringCodec.UTF8, ByteArrayCodec.INSTANCE));
                manager = LettuceBasedProxyManager.builderFor(connection)
                        .withExpirationStrategy(ExpirationAfterWriteStrategy
                                .basedOnTimeForRefillingBucketUpToMax(Duration.ofMinutes(1)))
                        .build();
            }
            return manager;
        }
    }

    private void trip(RuntimeException e) {
        var now = System.nanoTime();
        skipUntil = now + cooldownNanos;
        skipping = true;
        // Log once per interval, without a stack trace: a dead Redis would otherwise flood the log.
        if (!logged || now - lastLog > LOG_INTERVAL_NANOS) {
            logged = true;
            lastLog = now;
            log.warn("Rate limit store unavailable, allowing requests for {}s: {}", cooldownNanos / 1_000_000_000,
                    e.toString());
        }
    }

    private static BucketConfiguration config(RateLimitProperties.Limit limit) {
        return BucketConfiguration.builder()
                .addLimit(Bandwidth.builder().capacity(limit.burst())
                        .refillGreedy(limit.rate(), Duration.ofSeconds(1)).build())
                .build();
    }

    @Override
    public synchronized void close() {
        if (connection != null) {
            connection.close();
        }
    }
}
