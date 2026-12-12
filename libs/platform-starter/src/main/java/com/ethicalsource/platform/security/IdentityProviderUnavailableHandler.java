package com.ethicalsource.platform.security;

import com.ethicalsource.platform.web.ProblemTypes;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.security.authentication.AuthenticationServiceException;
import org.springframework.security.core.AuthenticationException;
import org.springframework.security.web.AuthenticationEntryPoint;
import org.springframework.security.web.authentication.AuthenticationEntryPointFailureHandler;
import org.springframework.security.web.authentication.AuthenticationFailureHandler;

/**
 * Bearer failure handler. Spring Security reports an unreachable JWKS endpoint as AuthenticationServiceException
 * and rethrows it, which ends as a misleading 401 plus a stack trace per request; this answers 503 instead.
 */
public class IdentityProviderUnavailableHandler implements AuthenticationFailureHandler {

    public static final String TYPE = ProblemTypes.BASE + "identity-provider-unavailable";

    private static final Logger log = LoggerFactory.getLogger(IdentityProviderUnavailableHandler.class);
    private static final long LOG_INTERVAL_NANOS = TimeUnit.SECONDS.toNanos(30);

    private final AuthenticationFailureHandler entryPointHandler;
    private final AtomicLong lastLogged = new AtomicLong(System.nanoTime() - LOG_INTERVAL_NANOS);

    public IdentityProviderUnavailableHandler(AuthenticationEntryPoint entryPoint) {
        this.entryPointHandler = new AuthenticationEntryPointFailureHandler(entryPoint);
    }

    @Override
    public void onAuthenticationFailure(HttpServletRequest request, HttpServletResponse response,
            AuthenticationException exception) throws IOException, jakarta.servlet.ServletException {
        if (!(exception instanceof AuthenticationServiceException)) {
            entryPointHandler.onAuthenticationFailure(request, response, exception);
            return;
        }
        logThrottled(exception);
        response.setStatus(HttpStatus.SERVICE_UNAVAILABLE.value());
        response.setContentType(MediaType.APPLICATION_PROBLEM_JSON_VALUE);
        response.setCharacterEncoding(StandardCharsets.UTF_8.name());
        // Fixed body: the exception text names internal hosts.
        response.getWriter().write("{\"type\":\"" + TYPE + "\",\"title\":\"Service Unavailable\",\"status\":503,"
                + "\"detail\":\"The identity provider is unreachable; retry shortly\"}");
    }

    private void logThrottled(AuthenticationException exception) {
        var now = System.nanoTime();
        var last = lastLogged.get();
        if (now - last >= LOG_INTERVAL_NANOS && lastLogged.compareAndSet(last, now)) {
            log.warn("Identity provider unreachable, answering 503 (logged once per 30s): {}", exception.getMessage());
        }
    }
}
