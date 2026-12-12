package com.ethicalsource.gateway;

import com.ethicalsource.platform.web.ProblemTypes;
import io.github.bucket4j.Bandwidth;
import io.github.bucket4j.BucketConfiguration;
import io.github.bucket4j.ConsumptionProbe;
import io.github.bucket4j.distributed.proxy.ProxyManager;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.function.Supplier;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.web.filter.OncePerRequestFilter;

/** Token-bucket limiter backed by Redis, keyed by user (JWT subject) or client IP. */
class RateLimitFilter extends OncePerRequestFilter {

    static final String TYPE = ProblemTypes.BASE + "rate-limit-exceeded";
    private static final Logger log = LoggerFactory.getLogger(RateLimitFilter.class);

    private final Supplier<ProxyManager<String>> proxyManager;
    private final RateLimitProperties props;
    private final ClientKeyResolver keys;

    RateLimitFilter(Supplier<ProxyManager<String>> proxyManager, RateLimitProperties props, ClientKeyResolver keys) {
        this.proxyManager = proxyManager;
        this.props = props;
        this.keys = keys;
    }

    @Override
    protected boolean shouldNotFilter(HttpServletRequest request) {
        // Platform probes must never be throttled.
        return request.getRequestURI().startsWith("/actuator/");
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        var limit = keys.isAuthenticated() ? props.authenticated() : props.anonymous();
        var key = "esp:ratelimit:" + keys.resolve(request);
        var config = BucketConfiguration.builder()
                .addLimit(Bandwidth.builder().capacity(limit.burst())
                        .refillGreedy(limit.rate(), Duration.ofSeconds(1)).build())
                .build();

        ConsumptionProbe probe;
        try {
            probe = proxyManager.get().builder().build(key, config).tryConsumeAndReturnRemaining(1);
        } catch (RuntimeException e) {
            // Redis being down must not take the API down with it: fail open, loudly.
            log.error("Rate limiter unavailable, allowing request", e);
            chain.doFilter(request, response);
            return;
        }
        if (probe.isConsumed()) {
            chain.doFilter(request, response);
            return;
        }
        var retryAfter = Math.max(1, Duration.ofNanos(probe.getNanosToWaitForRefill()).plusSeconds(1).toSeconds());
        response.setStatus(HttpStatus.TOO_MANY_REQUESTS.value());
        response.setHeader(HttpHeaders.RETRY_AFTER, Long.toString(retryAfter));
        response.setContentType(MediaType.APPLICATION_PROBLEM_JSON_VALUE);
        response.setCharacterEncoding(StandardCharsets.UTF_8.name());
        response.getWriter().write("{\"type\":\"" + TYPE + "\",\"title\":\"Too Many Requests\",\"status\":429,"
                + "\"detail\":\"Rate limit exceeded, retry after " + retryAfter + " seconds\"}");
    }
}
