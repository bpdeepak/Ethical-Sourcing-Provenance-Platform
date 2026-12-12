# 0007. Platform service discovery, no Eureka or Config Server

Date: 2026-12-12
Status: accepted

## Context

Spring Cloud ships Eureka (discovery) and Config Server (central configuration). The platform
runs on Docker Compose locally and Kubernetes (kind) for deployment, and both already provide
those capabilities.

## Decision

Do not run Eureka or Config Server.

- **Discovery** is Docker DNS in Compose and Kubernetes Services in kind. Services are addressed
  by logical hostnames (`supplier`, `redis`, `keycloak`) and the gateway reads upstream URLs
  from environment variables such as `SUPPLIER_URL`.
- **Configuration** is env files (`deploy/config/*.env`, ADR 0004) rendered into Compose
  `env_file` and Kubernetes ConfigMaps; secrets come from `.env` / Secrets.
- Health-based routing relies on readiness probes; the platform removes unready pods from
  Service endpoints.

## Alternatives

- Eureka: adds a stateful component, client libraries and registration lag that duplicate what
  the platform does, and ties services to Spring.
- Config Server: central refreshable config needs a Git backend and bus; we do not need live
  refresh, and ConfigMaps keep config next to the manifests.

## Consequences

- No extra infrastructure to run, monitor or secure.
- Client-side load balancing and per-instance routing are not available; Service-level
  balancing is enough here.
- Eureka would be right if services ran outside one orchestrator (mixed VMs, several
  clusters or data centres) or needed instance-level metadata routing. Revisit then.
- Changing config needs a rollout (restart), not a live refresh.
