# 0004. One config source for Compose and Kubernetes

Date: 2026-12-12
Status: accepted

## Context

Services run both under Docker Compose and on kind. Maintaining two sets of connection
settings drifts quickly, and a setting that only works in one environment is found late.

## Decision

Services address dependencies by logical hostname (`postgres`, `kafka`, `keycloak`, `redis`,
`mailpit`, `otel-lgtm`) and read settings from env files under `deploy/config/`:

- `common.env`: everything shared, expressed with logical hostnames.
- `env/compose.env` and `env/kind.env`: only what differs, namely the public issuer URL, CORS
  origins and whether OpenTelemetry export is on.
- `<service>.env`: per-service settings such as database URLs.

Compose loads them through `env_file` in the order common, env overlay, service. Services do not
load `.env`: each secret a service needs is passed explicitly through `environment:` interpolation
(`${SUPPLIER_DB_PASSWORD}`), and on kind through a `secretKeyRef`. On kind the same files feed
ConfigMaps, so a value is edited in one place.

Hostnames resolve natively on Compose (service names). On kind each logical name is a
Kubernetes Service (or an `ExternalName` alias to the real one) in the application namespace,
so `keycloak:8080` and `kafka:9092` mean the same thing in both. The public issuer is the one
value that cannot be logical: it must match what browsers see, so it lives in the overlay
(`http://localhost:8180/realms/esp` on Compose, `http://auth.esp.localhost:8088/realms/esp` on kind).
Keycloak runs with a fixed `KC_HOSTNAME` and dynamic backchannel so the issuer stays stable while
services fetch keys over the internal address.

## Alternatives

- Separate Helm values and Compose files per environment: simple to start, but they drift.
- Kustomize or Helm templating for Compose settings: extra tooling for little gain.

## Consequences

- Secrets are not in these files; they come from the gitignored `.env` (Compose) or Secrets (kind).
- Changing a hostname means changing it in Compose service names and the kind aliases together.
- Host port overrides in `.env` do not rewrite the issuer in `compose.env`; if you move the
  Keycloak port, update the issuer to match.
