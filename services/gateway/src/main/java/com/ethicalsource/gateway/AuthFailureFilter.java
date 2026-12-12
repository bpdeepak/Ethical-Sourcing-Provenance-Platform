package com.ethicalsource.gateway;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import org.springframework.web.filter.OncePerRequestFilter;

/**
 * Runs before authentication: an IP whose 401 bucket is empty is rejected with 429, and each 401 spends a token.
 * Honest callers never fail auth, so users sharing a NAT are not throttled by anonymous limits.
 */
class AuthFailureFilter extends OncePerRequestFilter {

    private final RedisBuckets buckets;
    private final RateLimitProperties.Limit limit;
    private final ClientKeyResolver keys;

    AuthFailureFilter(RedisBuckets buckets, RateLimitProperties props, ClientKeyResolver keys) {
        this.buckets = buckets;
        this.limit = props.authfail();
        this.keys = keys;
    }

    @Override
    protected boolean shouldNotFilter(HttpServletRequest request) {
        return request.getRequestURI().startsWith("/actuator/");
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        var key = "esp:authfail:" + keys.clientIp(request);
        var estimate = buckets.estimate(key, limit);
        if (estimate.isPresent() && !estimate.get().canBeConsumed()) {
            TooManyRequests.write(response, estimate.get().getNanosToWaitForRefill());
            return;
        }
        chain.doFilter(request, response);
        if (response.getStatus() == HttpServletResponse.SC_UNAUTHORIZED) {
            buckets.consume(key, limit);
        }
    }
}
