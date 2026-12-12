# 0006. Spring Cloud Gateway Server WebMVC for the edge gateway

Date: 2026-12-12
Status: accepted

## Context

All browser traffic enters through one gateway that validates JWTs, rate-limits, correlates
requests and routes to services. Spring Cloud offers two servers: the reactive WebFlux one and
the servlet-based `spring-cloud-starter-gateway-server-webmvc`.

## Decision

Use **Gateway Server WebMVC** on virtual threads (Java 25).

- Virtual threads make blocking proxy I/O cheap, which removes the main reason to go reactive. They are
  switched on for both services by `spring.threads.virtual.enabled=true` in the platform starter defaults,
  and a test asserts that a request runs on a virtual thread.
- It is the same programming model as every service: servlet filters, Spring Security's
  servlet chain, `platform-starter` (JWT validation, problem+json) reused unchanged.
- Routes are `RouterFunction` beans with upstream URLs bound from properties, so tests point
  them at WireMock.
- The rate limiter is our own servlet filter on Bucket4j with its Redis (Lettuce) proxy manager,
  not the built-in `rateLimit` filter. The built-in one has one capacity/period pair, no
  `Retry-After`, a non-problem 429 body, and cannot pick limits by authentication state.
  Key = JWT `sub`, else client IP; `X-Forwarded-For` is honoured only when the direct peer is
  in `ESP_RATELIMIT_TRUSTED_PROXIES`.
- Authentication failures are limited per client IP (default 10/s, burst 20, `ESP_RATELIMIT_AUTHFAIL_*`).
  The gateway's `AuthenticationEntryPoint` takes one token with a single atomic Redis call each time its own
  security chain rejects a request, and answers 429 instead of 401 once the bucket is empty. Valid callers
  and upstream 401s never touch this bucket, so users sharing a NAT are not affected by someone else's flood.
  The starter exposes its entry point as an overridable bean for this.
- Redis outages fail open and are bounded: 500ms connect timeout, no command queueing while disconnected,
  and a cooldown (default 5s) during which Redis is skipped, so a dead Redis costs one slow call per
  interval. Logging is once per 30s without stack traces, and the counter `esp.ratelimit.failopen` shows it.
- The gateway's Kubernetes pod waits only for Keycloak (`waitFor: keycloak:8080`). Redis and the supplier service
  are not waited for: the gateway fails open on Redis and answers 503 `upstream-unavailable` for a down
  supplier, so an outage of either must not block gateway restarts.
- When Keycloak's key endpoint is unreachable, the starter answers 503 `identity-provider-unavailable`
  (see ADR 0003). That 503 does not spend the caller's authentication-failure tokens.
- `X-Forwarded-For` lines are joined in order before the right-to-left walk, so a client cannot hide a
  spoofed value in a second header line.
- Upstream connection failures surface as 503 `upstream-unavailable` problem+json; the
  WebMVC proxy otherwise rethrows them as raw I/O exceptions.
- CORS is a `CorsConfigurationSource` bean named `corsConfigurationSource`; Spring Security
  applies it automatically, so preflights are answered before authentication.

## Alternatives

- Gateway Server WebFlux: mature and non-blocking, but a second programming model and a
  parallel security stack for one component.
- Envoy Gateway only (used on kind as the entry): good for TLS and routing, but JWT subject
  based limits and problem+json errors are easier to own in code.

## Consequences

- One request holds one virtual thread while proxying; fine at this scale, watch connection
  pool limits to upstreams under heavy load.
- Invalid-token floods still reach JWT validation (cheap, JWKS is cached) before being turned into 429s; accepted.
- Newer features of the WebFlux server arrive first; check the WebMVC docs before relying on one.
