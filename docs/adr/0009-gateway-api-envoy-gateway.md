# 0009. Gateway API with Envoy Gateway for the cluster edge

Date: 2026-12-12
Status: accepted

## Context

kind needs a way to reach the platform from the host: `esp.localhost` for the API and
`auth.esp.localhost` for Keycloak (issuer URLs must be browser-reachable). ingress-nginx was retired
in March 2026, and the Ingress API is frozen in favour of Gateway API.

## Decision

- Gateway API (`Gateway`, `HTTPRoute`) with **Envoy Gateway** (chart `v1.10.1`) as the controller.
  Gateway API CRDs (bundle v1.6.1) are installed by the same chart (`crds.enabled`), so there is one
  version to pin.
- A `GatewayClass` `eg` references an `EnvoyProxy` resource that sets the data-plane Service to
  `NodePort` with `nodePort: 30080` through a strategic-merge patch. Envoy Gateway creates that Service
  itself, so it cannot be declared directly. kind maps node port 30080 to host `127.0.0.1:8088`.
- Hostname routes: `esp.localhost` -> `gateway` service, `auth.esp.localhost` -> `keycloak`.
  `*.localhost` resolves to loopback without `/etc/hosts` edits.
- Envoy and the Spring Cloud Gateway app are different jobs and both stay. Envoy is the cluster
  edge: host routing, and later TLS and L4 concerns. The Spring gateway is the application edge: JWT
  validation, rate limiting, CORS and routing to services (ADR 0006).
- Client IP: Envoy appends the peer address to `X-Forwarded-For` by default, so no
  `ClientTrafficPolicy` is needed. The app gateway's direct peer is an Envoy pod, so
  `ESP_RATELIMIT_TRUSTED_PROXIES` is the kind pod subnet `10.244.0.0/16` (pinned in
  `deploy/kind/cluster.yaml` so both agree). The resolver walks the header from the right and takes the
  first untrusted hop.

## Alternatives

- ingress-nginx: retired.
- Traefik/Contour/Cilium Gateway: also viable; Envoy Gateway is the reference Gateway API implementation
  and uses the same Envoy as most service meshes.
- `kubectl port-forward`: no hostnames, needs a process per service.

## Consequences

- Caveat: with a NodePort behind Docker's port mapping, source NAT can replace the real client address
  with the Docker bridge or node IP, so all host clients may share one rate-limit bucket locally. This
  is a property of kind, not of the chart; a real load balancer preserves the address.
- Operators and CRDs must exist before the `esp` chart installs (`make kind-up` first).
