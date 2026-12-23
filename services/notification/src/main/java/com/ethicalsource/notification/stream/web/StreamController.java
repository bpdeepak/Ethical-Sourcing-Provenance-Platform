package com.ethicalsource.notification.stream.web;

import com.ethicalsource.notification.stream.StreamRegistry;
import com.ethicalsource.notification.stream.TooManyStreamsException;
import com.ethicalsource.platform.security.CurrentUser;
import com.ethicalsource.platform.security.Role;
import jakarta.servlet.http.HttpServletResponse;
import java.time.Instant;
import java.util.Objects;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

@RestController
class StreamController {

    private final StreamRegistry registry;

    StreamController(StreamRegistry registry) {
        this.registry = registry;
    }

    @GetMapping(path = "/api/notifications/stream", produces = MediaType.TEXT_EVENT_STREAM_VALUE)
    SseEmitter stream(CurrentUser user, JwtAuthenticationToken token, HttpServletResponse response) {
        user.requireAny(Role.OFFICER, Role.SUPPLIER, Role.AUDITOR);
        response.setHeader(HttpHeaders.CACHE_CONTROL, CacheControl.noStore().getHeaderValue());
        // nginx would otherwise hold events back until its buffer fills
        response.setHeader("X-Accel-Buffering", "no");
        // A token without an expiry gets no streaming time rather than unlimited time
        var expiresAt = Objects.requireNonNullElseGet(token.getToken().getExpiresAt(), Instant::now);
        try {
            return registry.open(user, expiresAt);
        } catch (TooManyStreamsException e) {
            response.setHeader(HttpHeaders.RETRY_AFTER, "30");
            throw e;
        }
    }
}
