# Architecture overview

Two views: what runs today (phase 3c of 8), and the target design from the
[design spec](../superpowers/specs/2026-12-12-provenance-platform-rebuild-design.md). Do not read
the second as a description of the current code.

## Phase 3c: what runs today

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
    sup["supplier<br/>suppliers, sites, certificates,<br/>trust score, eligibility"]
    prov["provenance<br/>assets, lineage, hash-chained ledger"]
    comp["compliance<br/>rules, alerts, audits"]
    notif["notification<br/>inbox, live stream,<br/>email, action log"]
    kc["Keycloak 26.8<br/>realm esp, own embedded DB"]
    redis[("Redis<br/>rate-limit buckets")]
    pg[("PostgreSQL 18<br/>database: supplier")]

    gw -- "/api/suppliers/**" --> sup
    gw -- "/api/provenance/**" --> prov
    gw -- "/api/compliance/**" --> comp
    gw -- "/api/notifications/**,<br/>/api/actions/**" --> notif
    prov -- "eligibility check (client credentials)" --> sup
    prov --> pgp[("PostgreSQL 18<br/>database: provenance")]
    prov -- "provenance.events.v1<br/>(transactional outbox)" --> kafka
    prov -. "fetch signing keys, service token" .-> kc
    gw --> redis
    gw -. "fetch signing keys" .-> kc
    sup -. "fetch signing keys" .-> kc
    sup --> pg
    sup -- "supplier.events.v1<br/>(transactional outbox)" --> kafka
    comp --> pgc[("PostgreSQL 18<br/>database: compliance")]
    comp -- "compliance.events.v1<br/>(transactional outbox)" --> kafka
    kafka -- "supplier.events.v1,<br/>provenance.events.v1" --> comp
    kafka -- "compliance.events.v1" --> sup
    comp -. "fetch signing keys, list auditors" .-> kc
    sup -- "actions.events.v1" --> kafka
    comp -- "actions.events.v1" --> kafka
    kafka -- "supplier.events.v1,<br/>compliance.events.v1,<br/>actions.events.v1" --> notif
    notif --> pgn[("PostgreSQL 18<br/>database: notification")]
    notif -- "SMTP" --> mailpit["Mailpit"]
    notif -. "fetch signing keys, look up recipients" .-> kc

    kafka[("Kafka")]

    subgraph idle["Not used by any service yet"]
        direction TB
        minio[("MinIO<br/>(optional, off by default)")]
        pg5[("2 other databases<br/>(empty, same Postgres)")]
    end

    lgtm["Grafana LGTM<br/>Compose: make up-full only<br/>kind: KIND_FULL=1 only"]
    gw -. "OTel traces (when enabled)" .-> lgtm
    sup -. "OTel traces (when enabled)" .-> lgtm
    comp -. "OTel traces (when enabled)" .-> lgtm
    notif -. "OTel traces (when enabled)" .-> lgtm
```

How a request flows:

1. The client asks Keycloak for a token (the app's client `esp-spa` uses authorization code with PKCE;
   scripts use the `esp-dev` password grant).
2. The request reaches the gateway directly on Compose, or through Envoy Gateway on kind
   (Gateway API `HTTPRoute`, [ADR 0009](../adr/0009-gateway-api-envoy-gateway.md)).
3. The gateway validates the JWT (signature, issuer, audience `esp-api`), applies rate limits
   kept in Redis, and proxies `/api/suppliers/**` to supplier, `/api/provenance/**` to provenance,
   `/api/compliance/**` to compliance, and `/api/notifications/**` and `/api/actions/**` to notification.
4. The supplier service validates the token again, so it is safe if called without the gateway,
   and maps roles and the `supplier_id` claim to a `CurrentUser`.
5. Errors, including 401 and 403, are RFC 9457 `application/problem+json`.

How services react to each other: compliance consumes supplier and provenance events, evaluates its rules
([ADR 0023](../adr/0023-compliance-rule-catalogue.md)) and publishes violations, alerts and audit results.
Supplier consumes those and adjusts the trust score. Both retry through their own topics and end in a
dead-letter topic ([ADR 0024](../adr/0024-consuming-events.md)).

## Notifications and the action log

Modules (checked by `ModularityTest`): `inbox` (event mapping, rows, read state, preferences), `stream` (SSE),
`email` (queue and worker), `directory` (Keycloak users), `actions` (action log).

- `notification` turns compliance and supplier events into one row per audience, then tells open streams through
  Postgres `LISTEN/NOTIFY` and queues an email
  ([ADR 0027](../adr/0027-notification-audiences-and-inbox.md),
  [ADR 0028](../adr/0028-live-updates-over-sse.md)).
- Supplier and compliance publish every `@Audited` decision to `actions.events.v1` through their outbox, and
  `notification` keeps it in an append-only log ([ADR 0029](../adr/0029-audited-action-log.md)).
- The notification database is `notification` (Flyway `V1` and `V2`).
- In the browser, one tab holds the stream and passes its events to the others; an event only marks cached queries
  as stale ([ADR 0030](../adr/0030-one-live-stream-per-browser.md)).
- The action log gets actors' names from Keycloak when it is read
  ([ADR 0031](../adr/0031-names-resolved-on-read.md)).

## Supplier service and the event flow

Modules (Spring Modulith, checked by `ModularityTest`): `supplier` (aggregate, lifecycle, sites), `certificate`,
`trust`, `eligibility`, `events` (envelope mapping and topic). Persistence is Spring Data JDBC
([ADR 0011](../adr/0011-spring-data-jdbc.md)).

```mermaid
flowchart LR
    api["REST call"] --> agg["Supplier / Certificate aggregate<br/>save + domain event"]
    agg -- "same transaction" --> ob[("event_publication +<br/>outbox_record")]
    ob -- "Namastack poller, per-key order" --> kafka{{"Kafka<br/>supplier.events.v1<br/>key = supplier id"}}
    job["certificate expiry job"] --> agg
    agg -. "CertificateExpired (in process)" .-> trust["trust listener<br/>score -10, auto-ban below 40"]
    trust --> agg
```

- Every state change writes its event to the outbox in the same transaction, then Kafka gets it
  at-least-once and in order per supplier ([ADR 0012](../adr/0012-transactional-outbox-modulith-namastack.md)).
  Consumers must dedupe by `eventId`.
- Messages use a versioned JSON Schema envelope from `libs/contracts`
  ([ADR 0013](../adr/0013-event-contracts-json-schema.md)).
- The trust score moves only through domain events, with optimistic locking and retry
  ([ADR 0014](../adr/0014-trust-score-event-driven.md)).
- `GET /api/suppliers/{id}/eligibility?material=COTTON` tells provenance whether a supplier may back a
  ledger write. Reasons: `SUPPLIER_BANNED`, `SUPPLIER_NOT_APPROVED`, `NO_VALID_CERTIFICATE_FOR_MATERIAL`.
- A certificate number is unique only among live claims (partial unique index on `PENDING_VERIFICATION` and
  `VERIFIED`), so rejecting a squatter frees the number.
- Concurrent edits to one supplier answer 409 `concurrent-modification`.

## Provenance service and the write flow

Modules (checked by `ModularityTest`): `asset` (state, commands, visibility, reads), `ledger` (hashing, append,
verify), `lineage` (recursive CTE queries), `ethics` (eligibility gate), `events` (envelope mapping), `web`.

```mermaid
sequenceDiagram
    participant C as Client
    participant A as Gate aspect
    participant S as supplier
    participant T as Transaction
    participant K as Kafka
    C->>A: POST create / ship / receive / transform
    A->>S: eligibility per material (parallel, 3 s budget, breaker)
    S-->>A: eligible or reasons
    Note over A,T: refused: 422 reasons, unreachable: 503, no write
    A->>T: open transaction (no check connection held during the call)
    T->>T: lock assets, update state, append hashed ledger event, lineage edges
    T->>T: LedgerEventRecorded into the outbox
    T-->>C: 201 (a replay of the same requestId returns current state, no supplier call)
    T-)K: provenance.events.v1, key = acting supplier id
```

- The eligibility call happens before the transaction and fails closed
  ([ADR 0017](../adr/0017-ethical-check-fails-closed.md)), authenticated by a Keycloak service account
  ([ADR 0018](../adr/0018-service-to-service-client-credentials.md)).
- Every write appends a hash-chained ledger event; `GET /api/provenance/assets/{id}/verify` re-checks the chain
  ([ADR 0015](../adr/0015-provenance-ledger-hash-chain.md)).
- Trace and verify walk the lineage with recursive CTEs, capped and timed
  ([ADR 0016](../adr/0016-lineage-recursive-ctes.md)).
- The provenance database is `provenance` (Flyway `V1` outbox, `V2` ledger, assets and lineage).

Notes on the picture:

- Only `gateway`, `supplier`, `provenance`, `compliance` and `notification` are application services. They read their settings from env
  files in `deploy/config/` ([ADR 0004](../adr/0004-one-config-source-for-compose-and-kubernetes.md)).
- The supplier service owns its database through Flyway (`V1` to `V4`): suppliers and sites, the Modulith and
  Namastack outbox tables, certificates, and the trust score history.
- All six service databases are created on one Postgres instance
  ([ADR 0005](../adr/0005-database-per-service-on-shared-instance.md)). `supplier`, `provenance`,
  `compliance` and `notification` are connected to a service. The first three publish to Kafka; supplier,
  compliance and notification consume.
- Keycloak runs in `start-dev` mode with its own embedded database, not the Postgres above.
- Compose and kind differ in places: Compose runs Kafka 4.4.0 and plain containers; kind runs
  Kafka 4.3.2 through Strimzi and Postgres through CloudNativePG
  ([ADR 0010](../adr/0010-operators-strimzi-cloudnativepg.md)). Grafana LGTM and MinIO are
  optional: the `full` profile on Compose, `KIND_FULL=1` on kind. Grafana has no host port on kind.
- The Compose Postgres image is `pgvector/pgvector:pg18`, but no `vector` extension is created
  yet. The CloudNativePG image on kind does not include pgvector at all. Both matter in phase 6.

## Target design (planned, not built)

This is the design spec's architecture, simplified: it omits some edges (every service validates tokens
against Keycloak and reads its own database). Everything below except Keycloak, the gateway, the supplier
provenance, compliance and notification services (phase 2a, 2b, 3a, 3b) and the infrastructure that already runs (Postgres, Redis, Kafka, MinIO, Mailpit,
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

Phases: 1 foundation, 2 supplier and provenance core, 3 compliance and notifications,
4 frontend platform, 5 ML, 6 AI, 7 hardening, 8 production polish and public demo. See section 10
of the design spec.
