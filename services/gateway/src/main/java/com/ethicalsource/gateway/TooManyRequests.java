package com.ethicalsource.gateway;

import com.ethicalsource.platform.web.ProblemTypes;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;

/** Writes the 429 problem+json response with Retry-After. */
final class TooManyRequests {

    static final String TYPE = ProblemTypes.BASE + "rate-limit-exceeded";

    private TooManyRequests() {}

    static void write(HttpServletResponse response, long nanosToWait) throws IOException {
        var retryAfter = Math.max(1, Duration.ofNanos(nanosToWait).plusSeconds(1).toSeconds());
        response.setStatus(HttpStatus.TOO_MANY_REQUESTS.value());
        response.setHeader(HttpHeaders.RETRY_AFTER, Long.toString(retryAfter));
        response.setContentType(MediaType.APPLICATION_PROBLEM_JSON_VALUE);
        response.setCharacterEncoding(StandardCharsets.UTF_8.name());
        response.getWriter().write("{\"type\":\"" + TYPE + "\",\"title\":\"Too Many Requests\",\"status\":429,"
                + "\"detail\":\"Rate limit exceeded, retry after " + retryAfter + " seconds\"}");
    }
}
