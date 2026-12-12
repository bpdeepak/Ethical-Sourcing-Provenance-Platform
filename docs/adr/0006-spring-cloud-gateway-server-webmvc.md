# 0006. Spring Cloud Gateway Server WebMVC for the edge gateway

Date: 2026-12-12
Status: accepted

## Context

All browser traffic enters through one gateway that validates JWTs, rate-limits, correlates
requests and routes to services. Spring Cloud offers two servers: the reactive WebFlux one and
the servlet-based `spring-cloud-starter-gateway-server-webmvc`.

## Decision

Use **Gateway Server WebMVC** on virtual threads (Java 25).

- Virtual threads make blocking proxy I/O cheap, which removes the main reason to go reactive.
- It is the same programming model as every service: servlet filters, Spring Security's
  servlet chain, `platform-starter` (JWT validation, problem+json) reused unchanged.
- Routes are `RouterFunction` beans with upstream URLs bound from properties, so tests point
  them at WireMock.
- The rate limiter is our own servlet filter on Bucket4j with its Redis (Lettuce) proxy manager,
  not the built-in `rateLimit` filter. The built-in one has one capacity/period pair, no
  `Retry-After`, a non-problem 429 body, and cannot pick limits by authentication state.
  Key = JWT `sub`, else client IP; `X-Forwarded-For` is honoured only when the direct peer is
  in `ESP_RATELIMIT_TRUSTED_PROXIES`. If Redis is down the limiter fails open and logs an error.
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
- Throttling happens after JWT validation, so floods of invalid tokens are not rate-limited
  by this filter; the edge proxy should cap those.
- Newer features of the WebFlux server arrive first; check the WebMVC docs before relying on one.
