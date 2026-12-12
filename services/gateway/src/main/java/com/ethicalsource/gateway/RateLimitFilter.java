package com.ethicalsource.gateway;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import org.springframework.web.filter.OncePerRequestFilter;

/** Per-caller token bucket keyed by user (JWT subject) or client IP; runs after authentication. */
class RateLimitFilter extends OncePerRequestFilter {

    private final RedisBuckets buckets;
    private final RateLimitProperties props;
    private final ClientKeyResolver keys;

    RateLimitFilter(RedisBuckets buckets, RateLimitProperties props, ClientKeyResolver keys) {
        this.buckets = buckets;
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
        var probe = buckets.consume("esp:ratelimit:" + keys.resolve(request), limit);
        if (probe.isEmpty() || probe.get().isConsumed()) {
            chain.doFilter(request, response);
            return;
        }
        TooManyRequests.write(response, probe.get().getNanosToWaitForRefill());
    }
}
