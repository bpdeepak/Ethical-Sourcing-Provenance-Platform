# Architecture decision records

One file per significant decision, using [the template](0000-template.md). All are accepted.

| # | Decision |
| --- | --- |
| [0001](0001-record-architecture-decisions.md) | Record architecture decisions |
| [0002](0002-gradle-multi-project.md) | Gradle multi-project build with convention plugins |
| [0003](0003-keycloak-identity-provider.md) | Keycloak as identity provider |
| [0004](0004-one-config-source-for-compose-and-kubernetes.md) | One config source for Compose and Kubernetes |
| [0005](0005-database-per-service-on-shared-instance.md) | Database per service on one shared Postgres instance |
| [0006](0006-spring-cloud-gateway-server-webmvc.md) | Spring Cloud Gateway Server WebMVC for the edge gateway |
| [0007](0007-platform-service-discovery-no-eureka.md) | Platform service discovery, no Eureka or Config Server |
| [0008](0008-container-images.md) | Container images: multi-stage Dockerfile with layered jars |
| [0009](0009-gateway-api-envoy-gateway.md) | Gateway API with Envoy Gateway for the cluster edge |
| [0010](0010-operators-strimzi-cloudnativepg.md) | Operators for Kafka and Postgres on Kubernetes |
| [0011](0011-spring-data-jdbc.md) | Spring Data JDBC for persistence |
| [0012](0012-transactional-outbox-modulith-namastack.md) | Transactional outbox with Spring Modulith and Namastack |
| [0013](0013-event-contracts-json-schema.md) | Event contracts as versioned JSON Schema |
| [0014](0014-trust-score-event-driven.md) | Trust score moves only through domain events |
| [0015](0015-provenance-ledger-hash-chain.md) | Provenance ledger: append-only events with a per-asset hash chain |
| [0016](0016-lineage-recursive-ctes.md) | Lineage as recursive CTEs in PostgreSQL |
| [0017](0017-ethical-check-fails-closed.md) | The ethical check is synchronous and fails closed |
| [0018](0018-service-to-service-client-credentials.md) | Service-to-service calls use OAuth2 client credentials |
| [0019](0019-spa-same-origin-serving.md) | The SPA is served from the same origin as the API |
| [0020](0020-browser-auth-pkce-in-memory.md) | Browser sign-in uses PKCE with tokens in memory |
| [0021](0021-typed-api-client-from-openapi-snapshots.md) | The API client is typed from committed OpenAPI snapshots |
| [0022](0022-supplier-directory.md) | A supplier directory for names across suppliers |
| [0023](0023-compliance-rule-catalogue.md) | A typed rule catalogue instead of an expression language |
| [0024](0024-consuming-events.md) | Consuming events: retry topics, a dead-letter topic and idempotent handlers |
| [0025](0025-audit-failure-choreography.md) | The audit-failure flow is choreography, with a feedback-loop guard |
| [0026](0026-auditor-directory-keycloak-admin-api.md) | The auditor directory comes from the Keycloak Admin API |
| [0027](0027-notification-audiences-and-inbox.md) | Notifications go to audiences, and email is a queue in Postgres |
| [0028](0028-live-updates-over-sse.md) | Live updates over Server-Sent Events, with the inbox as the truth |
| [0029](0029-audited-action-log.md) | An append-only action log, written through the outbox |
| [0030](0030-one-live-stream-per-browser.md) | One live stream per browser, shared between tabs |
| [0031](0031-names-resolved-on-read.md) | Names in the action log are resolved when it is read |
