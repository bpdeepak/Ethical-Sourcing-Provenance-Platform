package com.ethicalsource.gateway;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import org.springframework.security.core.AuthenticationException;
import org.springframework.security.web.AuthenticationEntryPoint;

/**
 * Called only when the gateway's own security chain rejects a request, so upstream 401s and valid callers never
 * reach it. Each failure takes one token from the client IP's bucket in a single atomic Redis call; when the
 * bucket is empty the 401 becomes a 429.
 */
class AuthFailureEntryPoint implements AuthenticationEntryPoint {

    private final AuthenticationEntryPoint delegate;
    private final RedisBuckets buckets;
    private final RateLimitProperties.Limit limit;
    private final ClientKeyResolver keys;

    AuthFailureEntryPoint(AuthenticationEntryPoint delegate, RedisBuckets buckets, RateLimitProperties.Limit limit,
            ClientKeyResolver keys) {
        this.delegate = delegate;
        this.buckets = buckets;
        this.limit = limit;
        this.keys = keys;
    }

    @Override
    public void commence(HttpServletRequest request, HttpServletResponse response,
            AuthenticationException authException) throws IOException, jakarta.servlet.ServletException {
        var probe = buckets.consume("esp:authfail:" + keys.clientIp(request), limit);
        if (probe.isPresent() && !probe.get().isConsumed()) {
            TooManyRequests.write(response, probe.get().getNanosToWaitForRefill());
            return;
        }
        delegate.commence(request, response, authException);
    }
}
