# Phase 2b — Provenance service: design

Date: 2026-12-13. Parent spec: `docs/superpowers/specs/2026-12-12-provenance-platform-rebuild-design.md`
(§6.1, §6.6, §10a). Builds on phase 2a (merged as PR #2): supplier service, eligibility endpoint,
`libs/contracts`, Modulith + Namastack outbox.

Items marked **(my call)** were decided by the designer, not the owner; the owner can overturn any of them.

## 1. Intent

The product promise is "trace a product's lineage from raw material to finished good and prove nobody
rewrote it". 2b builds that core: suppliers record what happened to batches of material, the platform
keeps a tamper-evident ledger, and anyone authorised can trace a batch back to its origins or forward
to everything made from it. Every write is gated by a live compliance check against the supplier
service.

Why it matters for this repo: it is a portfolio piece for backend interviews. 2b carries the strongest
talking points of the project: N→M lineage in plain Postgres with recursive CTEs, a hash chain that
follows a DAG, an append-only ledger enforced by the database, a synchronous call that fails closed
behind a circuit breaker, and service-to-service auth with client credentials. Every choice needs an
ADR the owner can defend.

## 2. Goals, non-goals, anti-goals

**Goals**
- New `services/provenance` (Java, Spring Boot 4.2, Spring Data JDBC, Spring Modulith), its own DB,
  wired into Compose, Helm/kind, Tilt, gateway, CI and smoke like `supplier`.
- Ledger operations: CREATE (harvest/extract), TRANSFORM (N inputs → M outputs), SHIP, RECEIVE,
  CANCEL_SHIPMENT.
- Per-batch hash chain that follows the lineage DAG; integrity verification endpoint.
- Trace back and trace forward over the lineage graph.
- `@EthicalCheck` gating every write through supplier's eligibility endpoint.
- `LedgerEventRecorded` published through the transactional outbox to Kafka.
- Demo seed: the cotton → yarn → fabric → garment chain across four suppliers.

**Non-goals (later phases)**
- Screens (2c). Public consumer journey page and its public read API (phase 4).
- Mass-balance / yield rules and `RuleViolated` (phase 3, compliance). 2b records quantities only.
- Consuming supplier events in provenance (not needed: eligibility is checked live).
- Shipping to the brand as a party; receiver rejecting a shipment; partial consumption of a batch
  (see §5.2 for how leftovers are modelled); `@Audited` (phase 3); `traceparent` (phase 7).

**Anti-goals (would be a failure even if it works)**
- A ledger row can be changed or deleted by the application or by an ordinary SQL `UPDATE`.
- A write succeeds while supplier is down or the supplier is banned (stale compliance data).
- A client retry after a timeout creates a duplicate batch or a duplicate shipment.
- A supplier can move, ship or transform a batch it does not hold, or push a batch onto another
  supplier without that supplier confirming receipt.
- Trace queries that only work on toy graphs (no cycle guard, no depth limit, no index use).

## 3. Constraints (inherited)

Spring Boot 4.2 / Spring Cloud 2026.0 / Modulith 2.2 / Testcontainers 2; Spring Data JDBC, not JPA
(ADR 0011); outbox = Modulith `externalization.mode=outbox` + Namastack (ADR 0012); JSON Schema
contracts in `libs/contracts` with the shared envelope (ADR 0013); config only from env with defaults,
one `deploy/config/<service>.env` for Compose and Helm; every phase runs on Compose **and** kind; PR
into `main`, conventional commits, individual commits kept.

## 4. Approaches considered (owner picked A)

| | Approach | Trade-off |
|---|---|---|
| **A** | **Append-only `ledger_event` table + current-state `asset` table + `lineage_edge`, all written in one transaction; outbox event in the same transaction** | **Picked.** Conventional audit-ledger pattern; fits Spring Data JDBC aggregates; row lock on the asset serialises same-batch writes; Postgres trigger makes append-only real. |
| B | Full event sourcing (state rebuilt by replay, snapshots) | Rule checks and traces need projections anyway → A plus replay plumbing, nothing extra to show. |
| C | Ledger only, state derived by "latest event per asset" queries | Slower, harder to lock correctly, pushes the hard parts into SQL. |

Custody handover: owner picked **two-step** (SHIP to a named supplier → IN_TRANSIT → receiver records
RECEIVE) over one-step transfer, because it stops a supplier dumping batches on another and records real
ship/receive times and places for the phase-5 "impossible travel" anomaly feature.

## 5. Design

### 5.1 Data model (Postgres, Flyway, database `provenance`)

- `asset` — one batch/lot. `id uuid`, `material` (code, same pattern as supplier's
  `^[A-Z][A-Z_]{1,31}$`), `quantity numeric(18,3) > 0`, `unit` (whitelist: `kg`, `g`, `t`, `m`, `m2`,
  `l`, `pcs` — UCUM-style, **my call**), `holder_supplier_id`, `site_id uuid` (where the batch is now:
  set on CREATE/TRANSFORM output, updated on RECEIVE), `status`
  (`ACTIVE`, `IN_TRANSIT`, `CONSUMED`), `consigned_to` (supplier id while in transit), `head_hash`,
  `created_at`, `version` (optimistic lock for the aggregate; same-asset writes also take
  `SELECT … FOR UPDATE`).
- `ledger_event` — append-only. `id uuid`, `request_id uuid` + `request_hash char(64)`, unique on
  `(actor_supplier_id, request_id)` (idempotency, §5.6), `type`,
  `actor_supplier_id`, `actor_user` (JWT subject), `site_id`, `occurred_at` (server clock, truncated to
  microseconds so it round-trips through `timestamptz`),
  `payload jsonb` (operation details: quantities, recipient, etc.), `prev_hashes text[]` (sorted),
  `hash char(64)`, `seq bigint` (global, for stable ordering).
- `ledger_event_asset` — which assets an event touched: `(event_id, asset_id, role)` with role
  `SUBJECT` (create/ship/receive/cancel), `INPUT`, `OUTPUT`. Index on `asset_id`.
- `lineage_edge` — `(parent_asset_id, child_asset_id, event_id)`, PK on the pair, index on both
  columns. Written only by TRANSFORM.
- A trigger `BEFORE UPDATE OR DELETE` on `ledger_event`, `ledger_event_asset`, `lineage_edge` raises
  an exception; `TRUNCATE` is blocked by a statement-level trigger, since the app role owns the tables and a revoke
  would not bind it (**my call**, documented in
  the ADR as "the app cannot rewrite history; a DB superuser still can, which is what the hash chain
  detects").
- Modulith + Namastack outbox tables, same DDL as supplier V2.

### 5.2 Operations and rules

All writes are by a user with role `supplier`, acting as the `supplier_id` in their JWT. Officers
read everything; they do not write ledger events in 2b (**my call**).

| Operation | Endpoint (all under `/api/provenance`) | Rules |
|---|---|---|
| CREATE | `POST /assets` `{requestId, material, quantity, unit, siteId}` | Eligible for `material` at `siteId`. New asset ACTIVE, held by actor, at `siteId`. Genesis `prevHashes = []`. No list of allowed materials: any code a certificate can name. |
| TRANSFORM | `POST /transformations` `{requestId, siteId, inputs:[assetId], outputs:[{material, quantity, unit}]}` | 1..20 inputs, 1..20 outputs (**my call**). Every input ACTIVE and held by actor. Eligible for every output material (one call per distinct material). At most 5 distinct output materials; their eligibility calls run in parallel and all failing reasons are merged into one 422 (**my call**). Any input→output material pair is accepted: 2b records facts, compliance judges them in phase 3. Inputs → CONSUMED, outputs created ACTIVE, held by actor at `siteId`; lineage edges input × output. Inputs are consumed whole; a leftover is modelled as an output of the same material (**my call**). |
| SHIP | `POST /assets/{id}/shipments` `{requestId, to: supplierId, siteId}` | Asset ACTIVE, held by actor, `to ≠ actor`. Actor eligible for the asset's material at the dispatch `siteId`. Recipient must exist (its eligibility is checked at RECEIVE, not here). Asset → IN_TRANSIT, `consigned_to = to`. |
| RECEIVE | `POST /assets/{id}/receipt` `{requestId, siteId}` | Asset IN_TRANSIT and `consigned_to = actor`. Receiver eligible for the material at `siteId`. Asset → ACTIVE, holder = receiver, `site_id = siteId`. |
| CANCEL_SHIPMENT | `POST /assets/{id}/shipments/cancel` `{requestId, reason}` | Asset IN_TRANSIT and holder = actor (the sender). Back to ACTIVE. Eligibility not checked (undoing a move must never be blocked) (**my call**). |

State errors → 409 problem (`asset-not-active`, `not-holder`, …); validation → 400; unknown asset →
404; optimistic-lock failure → 409 `concurrent-modification` via provenance's own advice (supplier's
lives in that service, not the starter).

### 5.3 Hash chain

- `hash = SHA-256(canonical bytes)` as lowercase hex. Canonical bytes = RFC 8785 (JCS) JSON of
  `{id, requestId, type, actorSupplierId, siteId, occurredAt, assets:[{id, role}] sorted, payload,
  prevHashes sorted}`; `occurredAt` as ISO-8601 UTC with exactly six fractional digits. Quantities are carried as decimal **strings** in the hashed form so number formatting can
  never change a hash (**my call**). A small hand-written canonicaliser for the types we emit
  (objects, arrays, strings, booleans, null) is enough; the ADR names JCS and why.
- `prevHashes` = current `head_hash` of every asset the event touches before the write (subject, or all
  inputs). After the write every touched asset's `head_hash` becomes this event's hash (outputs start
  their chain at the transform event). So the chain is a DAG, and different assets never serialise on
  each other.
- `GET /api/provenance/assets/{id}/verify` recomputes every event hash over the trace-back subgraph of
  the asset (all ancestors' events plus its own) and checks that each event's `prevHashes` matches the
  hashes of the events it claims. Response: `{valid, eventsChecked, firstBroken: {eventId, reason}?}`.
- Tamper test: an IT connects as superuser, disables the trigger, edits a payload, and asserts verify
  reports that event.

### 5.4 Trace

- `GET /api/provenance/assets/{id}/trace?direction=back|forward&maxDepth=50` → graph
  `{root, nodes:[{id, material, quantity, unit, holder, status, depth}], edges:[{parent, child,
  eventId}]}`. `maxDepth` default 50, cap 200 (**my call**).
- Recursive CTE over `lineage_edge` using `UNION` (dedupe on asset and depth; `UNION ALL` explodes on
  diamond-heavy graphs) and a depth limit; no `CYCLE` clause, as cycles are impossible by construction and
  `UNION` terminates anyway. A hard cap `esp.lineage.max-nodes` (10000) fails closed with 422
  `graph-too-large`, and lineage queries run with `SET LOCAL statement_timeout` (5 s). Executed
  with `JdbcClient` (ADR 0011 already allows that for non-aggregate queries).
- `GET /api/provenance/assets/{id}` (asset + its events, newest first) and
  `GET /api/provenance/assets?holder=&status=&material=` (paged) for the 2c screens.
- The lineage ADR records Neo4j/Apache AGE as rejected and includes an `EXPLAIN ANALYZE` of the trace
  query on a seeded graph of a few thousand edges.

### 5.5 `@EthicalCheck` and the supplier call

- Annotation on the service methods that write; an aspect resolves `(supplierId, materials, siteId)`
  from the method arguments via a small resolver per operation (**my call**: explicit resolver beats
  SpEL for testability).
- Supplier client: `@HttpExchange` interface on `RestClient`, with an OAuth2 client-credentials
  interceptor (Spring Security `OAuth2ClientHttpRequestInterceptor`). Keycloak gets a confidential
  client `esp-provenance` with a service account holding realm role `service`; its secret comes from
  `.env` / a Kubernetes Secret.
- Resilience: connect + read timeout (1 s / 2 s), **Spring Cloud CircuitBreaker with Resilience4j**
  around the call (Framework 7's built-in resilience has `@Retryable`/`@ConcurrencyLimit` but no circuit
  breaker). No retry on the write path (the client can retry; keeps latency bounded) (**my call**).
- Outcomes:
  - `eligible = true` → proceed.
  - `eligible = false` → `ComplianceViolationException` → **422** problem `compliance-violation` with
    `reasons` copied from supplier. Decided on `eligible`/`reasons`, never on `certificates[]`.
  - supplier 404 → 422 `compliance-violation`, reason `UNKNOWN_SUPPLIER` (a rejection, not an outage).
  - timeout, 5xx, connection error, circuit open → **503** problem `supplier-unavailable` with
    `Retry-After` (fail closed).
- **Site ownership**: supplier's eligibility endpoint gains an optional `site` query parameter; when
  given and the site doesn't belong to the supplier it adds reason `SITE_NOT_OWNED` (any `SiteKind`;
  sites have no status). Additive change to the 2a contract, made in supplier as part of 2b with its
  tests (one call covers both checks) (**my call**). CREATE, TRANSFORM, SHIP and RECEIVE all pass
  `site`; CANCEL_SHIPMENT makes no call.
- The call happens **before** the DB transaction opens, so no row lock or connection is held across
  HTTP. The window between check and commit (milliseconds) is accepted and stated in the ADR.

### 5.6 Idempotent writes

Every write carries a client-generated `requestId` (UUID), unique per acting supplier (a global
constraint would let one supplier probe another's ids). `request_hash` = SHA-256 of the canonical
request body. The replay lookup runs **first**, before the eligibility call: same id + same hash →
200 with the original result rebuilt from the stored event (same event id, same output asset ids), even
if supplier is down; same id + different hash → 409 `request-id-reused`. A race between two identical
first attempts is settled by the unique constraint (loser re-reads and replays) (**my call**: in the
body, not an `Idempotency-Key` header, so it is part of the hashed record and visible in the ledger).

### 5.7 Events

- `LedgerEventRecorded` v1 schema in `libs/contracts`: `{eventId, ledgerType, actorSupplierId, siteId,
  assets:[{id, role, material, quantity, unit}], consignedTo?, hash, prevHashes}` inside the standard
  envelope. `quantity` is a decimal **string** (pattern-checked) here and in the hashed form; the REST
  API accepts and returns JSON numbers. Topic `provenance.events.v1`.
- Kafka key = `actorSupplierId` (**my call**: per-supplier ordering is what compliance rules in phase 3
  reason about; per-asset ordering can't hold across a transform anyway). Envelope `eventId` = ledger
  event id, so outbox retries resend the same id. Accepted consequence: a shipment's SHIP (sender's key)
  and RECEIVE (receiver's key) can arrive out of order; consumers order them by asset state, not
  arrival.

### 5.8 Access control on reads

Officers: everything, including forward trace (impact analysis). Suppliers: assets they hold, have
held, or have been consigned (via `ledger_event_asset` + `actor_supplier_id`), plus **trace back** and
verify of those, including upstream batches of other suppliers (a buyer may know its supply chain).
**Forward trace is officer-only**: it would reveal a supplier's customers' customers (**my call**).
An asset a supplier may not see → 404, so existence isn't leaked. Visibility is checked on the root
asset only; the back-trace graph is returned whole. Auditors: no provenance access in 2b.

### 5.9 Platform wiring

- Gradle module `services/provenance`, Modulith modules: `asset` (aggregate, operations), `ledger`
  (hashing, append, verify), `lineage` (trace queries), `ethics` (`@EthicalCheck`, supplier client),
  `events` (envelope mapping), `web` advice. `ModularityTest` like supplier.
- Gateway route `/api/provenance/**`; Compose service + `deploy/config/provenance.env`; Helm values,
  CloudNativePG database `provenance`, Tilt resource; Keycloak realm: `esp-provenance` client and three
  more demo suppliers (`supplier.spinning@`, `supplier.weaving@`, `supplier.garment@` with
  `supplier_id` SUP-002..004).
- `scripts/seed-demo.sh` extended through the public APIs: four approved, certified suppliers with one
  site each; cotton harvested → shipped → received → spun to yarn (+ leftover) → … → garments. Idempotent
  by `requestId` constants.
- `scripts/smoke.sh` gains provenance checks: create, ship/receive, trace back from the garment reaches
  the cotton, verify is valid, a banned supplier gets 422, and supplier stopped → 503.
- Tests: unit (canonical JSON + hash vectors, asset state machine, aspect with a stubbed client), ITs
  with Postgres/Kafka/Keycloak containers and WireMock for supplier. **Containers are shared across ITs
  from day one** (one singleton Postgres/Kafka, few distinct contexts), learning from 2a's 12–16 min
  suite (**my call**).
- ADRs: 0015 ledger storage + hash chain + append-only enforcement; 0016 lineage in Postgres with
  recursive CTEs; 0017 `@EthicalCheck` as a synchronous call that fails closed (circuit breaker,
  timeouts, the check/commit window); 0018 service-to-service auth with client credentials.
- Spec §10a "Repo start and branching" corrected to the PR-per-phase flow.

## 6. Left to the builder

Exact package and class names; Flyway file split; problem-type URIs (follow 2a's); page sizes;
Resilience4j thresholds (sliding window, failure rate, open-state wait) as long as they are in config
and tested; WireMock vs a real supplier container per IT; how the seed derives deterministic
`requestId`s; whether supplier's test-time cleanup (2a handoff item 5) is folded in or left for later.
