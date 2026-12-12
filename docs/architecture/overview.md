# Architecture overview

Two views: what runs today (phase 1 of 8), and the target design from the
[design spec](../superpowers/specs/2026-12-12-provenance-platform-rebuild-design.md). Do not read
the second as a description of the current code.

## Phase 1: what runs today

```mermaid
flowchart LR
    client["Browser / curl"]

    subgraph edge["Entry"]
        direction TB
        compose_port["Compose: published port 8080"]
        envoy["kind: Envoy Gateway on 8088<br/>esp.localhost, auth.esp.localhost"]
    end

    client --> compose_port
    client --> envoy
    client -- "login: token request<br/>(Compose: localhost:8180)" --> kc

    compose_port --> gw
    envoy --> gw
    envoy -- "auth.esp.localhost" --> kc

    gw["gateway<br/>Spring Cloud Gateway (WebMVC)<br/>JWT check, rate limit, CORS"]
    sup["supplier<br/>GET /api/suppliers/me"]
    kc["Keycloak 26.8<br/>realm esp, own embedded DB"]
    redis[("Redis<br/>rate-limit buckets")]
    pg[("PostgreSQL 18<br/>database: supplier")]

    gw -- "/api/suppliers/**" --> sup
    gw --> redis
    gw -. "fetch signing keys" .-> kc
    sup -. "fetch signing keys" .-> kc
    sup --> pg

    subgraph idle["Running, not used by any service yet"]
        direction TB
        kafka[("Kafka")]
        minio[("MinIO")]
        mailpit["Mailpit"]
        pg5[("5 other databases<br/>(empty, same Postgres)")]
    end

    lgtm["Grafana LGTM<br/>Compose: make up-full only<br/>kind: always on"]
    gw -. "OTel traces (when enabled)" .-> lgtm
    sup -. "OTel traces (when enabled)" .-> lgtm
```

How a request flows:

1. The client asks Keycloak for a token (the demo logins use the `esp-dev` password grant; the
   planned SPA client `esp-spa` uses authorization code with PKCE).
2. The request reaches the gateway directly on Compose, or through Envoy Gateway on kind
   (Gateway API `HTTPRoute`, [ADR 0009](../adr/0009-gateway-api-envoy-gateway.md)).
3. The gateway validates the JWT (signature, issuer, audience `esp-api`), applies rate limits
   kept in Redis, and proxies `/api/suppliers/**` to the supplier service.
4. The supplier service validates the token again, so it is safe if called without the gateway,
   and maps roles and the `supplier_id` claim to a `CurrentUser`.
5. Errors, including 401 and 403, are RFC 9457 `application/problem+json`.

Notes on the picture:

- Only `gateway` and `supplier` are application services. Both read their settings from env
  files in `deploy/config/` ([ADR 0004](../adr/0004-one-config-source-for-compose-and-kubernetes.md)).
- The supplier database exists and Flyway is enabled, but there are no migrations or tables yet.
- All six service databases are created on one Postgres instance
  ([ADR 0005](../adr/0005-database-per-service-on-shared-instance.md)). Only `supplier` is
  connected to a service.
- Keycloak runs in `start-dev` mode with its own embedded database, not the Postgres above.
- Compose and kind differ in places: Compose runs Kafka 4.4.0 and plain containers; kind runs
  Kafka 4.3.2 through Strimzi and Postgres through CloudNativePG
  ([ADR 0010](../adr/0010-operators-strimzi-cloudnativepg.md)). Grafana LGTM is always deployed on
  kind but only in the `full` profile on Compose, and it has no host port on kind.
- The Compose Postgres image is `pgvector/pgvector:pg18`, but no `vector` extension is created
  yet. The CloudNativePG image on kind does not include pgvector at all. Both matter in phase 6.

## Target design (planned, not built)

This is the design spec's architecture, simplified: it omits some edges (every service validates tokens
against Keycloak and reads its own database). Everything below except Keycloak, the gateway, the supplier
service's identity endpoint and the infrastructure that already runs (Postgres, Redis, Kafka, MinIO, Mailpit,
Grafana LGTM) is future work.

```mermaid
flowchart TB
    spa["React SPA<br/>officer / supplier / auditor"]
    pub["Public journey page<br/>(consumer, no login)"]
    kc["Keycloak"]
    gw["gateway<br/>JWT, rate limit, routing, CORS"]

    spa -. "OIDC code + PKCE" .-> kc
    spa --> gw
    pub --> gw

    subgraph svc["Domain services, each owning one database in PostgreSQL 18"]
        sup["supplier-service<br/>suppliers, certificates, trust score"]
        prov["provenance-service<br/>assets, lineage, hash-chained ledger"]
        comp["compliance-service<br/>rules, alerts, audits"]
        doc["document-ai-service<br/>extraction, RAG assistant, MCP"]
        notif["notification-service<br/>inbox, SSE, email"]
        risk["risk-ml-service (Python)<br/>LightGBM + SHAP, anomaly detection"]
    end

    gw --> sup
    gw --> prov
    gw --> comp
    gw --> doc
    gw --> notif
    gw --> redis[("Redis<br/>rate limits, LLM cache")]

    prov -- "sync: eligibility check" --> sup
    doc -- "tools over read APIs" --> prov
    doc -- "tools over read APIs" --> sup
    doc -- "tools over read APIs" --> comp
    doc --> redis
    svc -. "validate tokens (signing keys)" .-> kc

    kafka{{"Kafka (KRaft)<br/>transactional outbox, idempotent consumers"}}
    svc <-- "events" --> kafka

    doc --> minio[("MinIO<br/>uploads")]
    notif --> mail["Mailpit"]
    risk --> mlflow[("MLflow")]
    doc -. "LLM APIs" .-> llm["Gemini / Groq / Ollama"]
    svc -. "OpenTelemetry" .-> obs["Grafana LGTM"]
```

Key ideas in the target, each to be covered by an ADR when it is built:

- **Synchronous calls** only where an answer is needed now (provenance asks supplier whether a
  supplier may write); **Kafka events** for facts others react to, published through a
  transactional outbox.
- **Audit-failure saga by choreography:** compliance closes an audit as failed, supplier lowers
  the trust score, risk-ml rescores, compliance re-evaluates rules, notification alerts the
  officer.
- **Tamper evidence** with a per-asset hash chain, not a blockchain.
- **Lineage** in Postgres with recursive CTEs, not a graph database.
- **LLM output is untrusted:** forced to a JSON schema, validated in code, and never changes a
  score without human confirmation.

Phases: 1 foundation (this), 2 supplier and provenance core, 3 compliance and notifications,
4 frontend platform, 5 ML, 6 AI, 7 hardening, 8 production polish and public demo. See section 10
of the design spec.
