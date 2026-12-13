# Phase 2b — Provenance Service Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** a new `provenance-service` where suppliers record what happens to batches of material
(create, N→M transform, two-step ship/receive, cancel), every record lands in an append-only,
hash-chained ledger, officers trace batches back and forward and verify integrity, and every
write is gated by a live eligibility call to supplier that fails closed.

**Architecture:** Spring Data JDBC `Asset` aggregate (current state) + append-only `ledger_event`,
`ledger_event_asset`, `lineage_edge` tables written by `JdbcClient` in the same transaction;
Postgres triggers reject UPDATE/DELETE/TRUNCATE on them. A non-transactional facade handles
idempotent replay, then calls a transactional writer whose methods carry `@EthicalCheck`; the
aspect runs **before** the transaction opens and calls supplier through an `@HttpExchange` client
with a client-credentials token and a Resilience4j circuit breaker. `LedgerEventRecorded` goes to
Kafka `provenance.events.v1` through the same Modulith + Namastack outbox as supplier.

**Tech Stack:** Java 25, Spring Boot 4.2.0, Spring Data JDBC + `JdbcClient`, Flyway, Spring
Modulith 2.2.0 (+ Namastack outbox), Spring Kafka, Spring Security OAuth2 client
(`OAuth2ClientHttpRequestInterceptor`), Spring Cloud CircuitBreaker Resilience4j (Spring Cloud
2026.0.0 BOM), Spring AOP, WireMock 3, Testcontainers 2 (Postgres 18, Kafka 4.4).

**Spec:** `docs/superpowers/specs/2026-12-13-phase-2b-provenance-design.md` (approved 2026-12-13),
parent `docs/superpowers/specs/2026-12-12-provenance-platform-rebuild-design.md` §6.1, §6.6, §10a.

## Global Constraints

- Branch `feat/phase-2b-provenance` (already cut from `main` 7fafa50, design doc committed). The owner
  opens and merges the PR. Individual conventional commits, no squash, subject ≤ 72 chars, no AI
  attribution anywhere.
- Spring Data JDBC only (ADR 0011); `JdbcClient` for ledger inserts, trace CTEs, visibility and
  verify queries. Jackson 3 (`tools.jackson.*`). Flyway owns every table (Modulith/Namastack schema
  init off, DDL copied like supplier `V2__event_outbox.sql`).
- New versions only in `gradle/libs.versions.toml`; check Maven Central for the latest patch. Use
  context7 before writing against: Spring Security `OAuth2ClientHttpRequestInterceptor` + client
  registration properties on Boot 4.2 (starter name changed in Boot 4), `@HttpExchange` client
  registration (`@ImportHttpServices` / `HttpServiceProxyFactory`), Spring Cloud CircuitBreaker
  Resilience4j config properties, Postgres `CYCLE` clause, Keycloak realm-import env placeholders.
- Package root `com.ethicalsource.provenance`; Modulith modules `asset`, `ledger`, `lineage`,
  `ethics`, `events`, plus `web` (advice). No cycles (`ModularityTest`).
- Material code `^[A-Z][A-Z_]{1,31}$`, normalised to upper case. Units: `kg`, `g`, `t`, `m`, `m2`,
  `l`, `pcs`. Quantity `numeric(18,3)`, > 0, at most 3 decimals. Transform: 1..20 inputs, 1..20
  outputs, ≤ 5 distinct output materials. Trace `maxDepth` default 50, max 200.
- Problem types (RFC 9457 via `PlatformException`, base `https://errors.ethicalsource.dev/`):
  400 `validation-failed`; 403 `forbidden`; 404 `not-found`; 409 `asset-not-active`,
  `not-holder`, `not-consignee`, `request-id-reused`, `concurrent-modification`;
  422 `compliance-violation` (property `reasons: string[]`); 503 `supplier-unavailable` with header
  `Retry-After: 5`.
- Eligibility reasons (stable codes): `SUPPLIER_NOT_APPROVED`, `SUPPLIER_BANNED`,
  `NO_VALID_CERTIFICATE_FOR_MATERIAL`, `SITE_NOT_OWNED` (new), `UNKNOWN_SUPPLIER` (provenance-side,
  for a supplier 404).
- Supplier client timeouts: connect 1 s, read 2 s; no retry on the write path; circuit breaker
  name `supplier`. All as env-overridable config.
- Kafka topic `provenance.events.v1`: 3 partitions, replication `ESP_KAFKA_REPLICATION_FACTOR`
  (default 1), key = acting supplier id.
- **One Spring context for every provenance IT**: all ITs extend `ProvenanceIT` (Task 3) and add no
  `@SpringBootTest` properties, `@MockitoBean`s or profiles of their own. Target
  `:services:provenance:test` < 4 min.
- Comments one line, explain why. ADRs in Task 11.

## Review Focus

1. **Client retries after a timeout** (same `requestId`, same body, the first attempt committed) —
   200 with the original event id and asset ids, no second ledger row, no eligibility call even if
   supplier is down now. Pinned in Task 6 (`IdempotencyIT`) and Task 8 (`replayNeedsNoSupplier`).
2. **Two suppliers race on one batch** (sender cancels while the receiver receives the same
   shipment) — exactly one wins, the other gets 409, the chain stays linear (each event's
   `prevHashes` is the hash of the one before). Pinned in Task 6 (`ShipReceiveRaceIT`).
3. **Supplier slow or down mid-write** (read timeout, 500, circuit open) — 503
   `supplier-unavailable` with `Retry-After`, nothing written, no DB connection held during the
   call. Pinned in Task 8 (`EthicalCheckIT`).
4. **Someone edits a ledger row with superuser rights** — verify on any descendant reports that
   event as `firstBroken`; a plain `UPDATE`/`DELETE`/`TRUNCATE` from the app fails. Pinned in
   Tasks 3 and 9.
5. **A supplier probing assets it never held** (by id, by trace forward, by verify) — 404 for
   reads it may not see, 403 for forward trace; nothing about the asset leaks. Pinned in Task 9
   (`VisibilityIT`).

---

### Task 1: Eligibility checks site ownership (supplier)

**Files:**
- Modify: `services/supplier/src/main/java/com/ethicalsource/supplier/eligibility/EligibilityService.java`,
  `.../eligibility/web/EligibilityController.java`
- Modify: `services/supplier/src/main/java/com/ethicalsource/supplier/supplier/Supplier.java` (add
  `boolean ownsSite(UUID siteId)` if no equivalent exists)
- Test: `.../eligibility/EligibilityServiceTest.java`, `.../eligibility/EligibilityApiIT.java`

**Interfaces:**
- Produces: `GET /api/suppliers/{id}/eligibility?material=COTTON&site=<uuid>`; `site` optional;
  when present and not one of the supplier's sites, `reasons` gains `SITE_NOT_OWNED` (in addition
  to any other reason) and `eligible=false`. Malformed UUID → 400. Response shape unchanged.
- `EligibilityService.check(CurrentUser user, String supplierId, String material, @Nullable UUID siteId): Eligibility`
  (the old 3-arg overload is removed; update callers).

- [ ] **Step 1: Write the failing tests** — `EligibilityServiceTest`: own site → eligible;
  another supplier's site → reasons `[SITE_NOT_OWNED]`; banned + foreign site → both reasons;
  `null` site → behaves as before. `EligibilityApiIT.siteParameter`: own site 200 eligible,
  random UUID → `SITE_NOT_OWNED`, `site=abc` → 400 problem+json.
- [ ] **Step 2: Run** `./gradlew :services:supplier:test --tests '*Eligibility*'` — FAIL.
- [ ] **Step 3: Implement.**
- [ ] **Step 4: Run** the same command — PASS.
- [ ] **Step 5: Commit** `feat(supplier): check site ownership in eligibility`.

### Task 2: `LedgerEventRecorded` contract

**Files:**
- Create: `libs/contracts/src/main/resources/schemas/provenance.LedgerEventRecorded.v1.json`,
  `libs/contracts/src/test/resources/samples/LedgerEventRecorded.json`
- Modify: `libs/contracts/src/main/java/com/ethicalsource/contracts/EventTypes.java`,
  `libs/contracts/src/test/java/com/ethicalsource/contracts/ContractSchemasTest.java`

**Interfaces:**
- Produces: `EventTypes.LEDGER_EVENT_RECORDED = "provenance.LedgerEventRecorded"`. Payload schema
  (all required unless `?`, `additionalProperties: false`):
  `eventId` uuid, `ledgerType` enum `CREATE|TRANSFORM|SHIP|RECEIVE|CANCEL_SHIPMENT`,
  `actorSupplierId` string `^SUP-\d{3,}$`, `siteId` uuid or null (null only for CANCEL_SHIPMENT),
  `assets` array (minItems 1) of `{id uuid, role enum SUBJECT|INPUT|OUTPUT, material string
  (material pattern), quantity string ^\d{1,15}(\.\d{1,3})?$, unit enum}`, `consignedTo?` string,
  `hash` string `^[0-9a-f]{64}$`, `prevHashes` array of the same.

- [ ] **Step 1: Write the failing tests** — sample (a TRANSFORM with 2 inputs, 2 outputs) is valid;
  `quantity` as a JSON number → error mentioning `quantity`; `role: "OTHER"` → error; hash of 63
  chars → error.
- [ ] **Step 2: Run** `./gradlew :libs:contracts:test` — FAIL.
- [ ] **Step 3: Implement** the schema and the constant.
- [ ] **Step 4: Run** — PASS.
- [ ] **Step 5: Commit** `feat(contracts): add LedgerEventRecorded v1`.

### Task 3: Provenance service skeleton, schema and shared IT base

**Files:**
- Create: `services/provenance/build.gradle.kts` (as supplier's, plus `spring-boot-starter-aop`,
  OAuth2 client starter, `spring-cloud-starter-circuitbreaker-resilience4j`, `wiremock` for tests),
  `.../ProvenanceApplication.java` (`@Modulithic`), `ClockConfig.java` (copy supplier's),
  `web/ConcurrencyAdvice.java` (copy supplier's, detail text "The asset was changed by someone else;
  reload and retry"), `src/main/resources/application.yml` (supplier's Modulith/Namastack block,
  `spring.application.name: provenance-service`, `springdoc.api-docs.path:
  /api/provenance/v3/api-docs`, `esp.security.public-paths` the same docs path, password
  `${PROVENANCE_DB_PASSWORD:}`),
  `db/migration/V1__event_outbox.sql` (byte copy of supplier `V2__event_outbox.sql`),
  `db/migration/V2__ledger.sql`
- Create (tests): `ModularityTest.java`, `ProvenanceIT.java` (abstract base),
  `src/test/resources/config/application.properties` (supplier's, but Namastack **on**),
  `LedgerSchemaIT.java`
- Modify: `settings.gradle.kts` (add `services:provenance` to the list)

**Interfaces:**
- Produces — schema `V2__ledger.sql` (spec §5.1):
  - `asset(id uuid PK, material varchar(32), quantity numeric(18,3) CHECK > 0, unit varchar(8),
    holder_supplier_id varchar(16), site_id uuid NOT NULL, status varchar(16), consigned_to
    varchar(16) NULL, head_hash char(64), created_at timestamptz, version bigint)`; indexes on
    `holder_supplier_id`, `consigned_to`, `(status, material)`; CHECK `status <> 'IN_TRANSIT' OR
    consigned_to IS NOT NULL`.
  - `ledger_event(id uuid PK, seq bigint GENERATED ALWAYS AS IDENTITY UNIQUE, request_id uuid,
    request_hash char(64), type varchar(24), actor_supplier_id varchar(16), actor_user varchar(100),
    site_id uuid NULL, occurred_at timestamptz, payload jsonb, prev_hashes text[], hash char(64)
    UNIQUE, UNIQUE (actor_supplier_id, request_id))`.
  - `ledger_event_asset(event_id uuid FK, asset_id uuid FK, role varchar(8), PK (event_id,
    asset_id))`, index on `(asset_id, event_id)`.
  - `lineage_edge(parent_asset_id uuid FK, child_asset_id uuid FK, event_id uuid FK, PK
    (parent_asset_id, child_asset_id))`, index on `child_asset_id`.
  - Function `forbid_ledger_change()` raising `ledger is append-only`; row triggers `BEFORE UPDATE
    OR DELETE` and statement triggers `BEFORE TRUNCATE` on the three ledger tables. (Replaces the
    spec's "revoke TRUNCATE" — the app role owns the tables, so a revoke would not bind; a TRUNCATE
    trigger does. Update spec §5.1 to match in Task 11.)
- Produces — test base `ProvenanceIT`: `@SpringBootTest @AutoConfigureMockMvc`, issuer/JWKS
  properties as supplier ITs, `ESP_OTEL_ENABLED=false`; **singleton** containers started in a static
  block (`postgres:18-alpine`, `apache/kafka:4.4.0`) and one static WireMock server (dynamic port)
  standing in for supplier and the Keycloak token endpoint, wired by one `@DynamicPropertySource`
  (`esp.supplier.url`, the client registration's `token-uri`, datasource, kafka bootstrap). Helpers:
  `RequestPostProcessor supplier(String supplierId)`, `officer()`, `auditor()`;
  `void stubEligible(String supplierId)` (any material/site → eligible),
  `void stubEligibility(String supplierId, String material, boolean eligible, String... reasons)`,
  `void stubToken()`; WireMock reset `@BeforeEach` then `stubToken()`.

- [ ] **Step 1: Write the failing tests** — `ModularityTest.verifies()` (`ApplicationModules.of(
  ProvenanceApplication.class).verify()`); `LedgerSchemaIT extends ProvenanceIT`: insert one row
  into each ledger table via `JdbcClient`, then `UPDATE`, `DELETE` and `TRUNCATE` each fail with a
  message containing `append-only`; inserting an `asset` with `status='IN_TRANSIT'` and null
  `consigned_to` fails.
- [ ] **Step 2: Run** `./gradlew :services:provenance:test` — FAIL (module missing).
- [ ] **Step 3: Implement** the files above.
- [ ] **Step 4: Run** — PASS; the app starts with Flyway V1–V2 applied.
- [ ] **Step 5: Commit** `feat(provenance): add service skeleton and append-only ledger schema`.

### Task 4: Canonical JSON and the ledger hash

**Files:**
- Create (package `com.ethicalsource.provenance.ledger`): `CanonicalJson.java`, `LedgerHasher.java`,
  `LedgerType.java`, `AssetRole.java`, `HashedEvent.java`
- Test: `CanonicalJsonTest.java`, `LedgerHasherTest.java`

**Interfaces:**
- Produces:
  - `enum LedgerType { CREATE, TRANSFORM, SHIP, RECEIVE, CANCEL_SHIPMENT }`,
    `enum AssetRole { SUBJECT, INPUT, OUTPUT }`.
  - `final class CanonicalJson { static byte[] bytes(Object value) }` — accepts `Map<String,?>`,
    `List<?>`, `String`, `Boolean`, `null`; anything else (incl. numbers) →
    `IllegalArgumentException`. RFC 8785 for these types: keys sorted by UTF-16 code units, no
    whitespace, strings escaped per JCS (`\b \t \n \f \r \" \\`, other < 0x20 as `\u00xx`
    lowercase), UTF-8 output.
  - `record HashedEvent(UUID id, UUID requestId, LedgerType type, String actorSupplierId,
    @Nullable UUID siteId, Instant occurredAt, List<AssetRef> assets, Map<String, Object> payload,
    List<String> prevHashes)` with `record AssetRef(UUID id, AssetRole role)`.
  - `final class LedgerHasher { static String hash(HashedEvent e); static Instant truncate(Instant) }`
    — SHA-256 hex (lowercase) of `CanonicalJson.bytes` of the map `{id, requestId, type,
    actorSupplierId, siteId, occurredAt, assets, payload, prevHashes}`; `assets` sorted by
    `(id, role)`, `prevHashes` sorted; UUIDs as lowercase strings; `occurredAt` formatted
    `yyyy-MM-dd'T'HH:mm:ss.SSSSSS'Z'` in UTC; `truncate` cuts to microseconds.

- [ ] **Step 1: Write the failing tests**
  - `CanonicalJsonTest`: `{"b":"1","a":[true,null,"é\n"]}` → exact bytes
    `{"a":[true,null,"é\n"],"b":"1"}` (with `\n` escaped); keys `"é"` vs `"z"` order by UTF-16;
    `Integer 1` → `IllegalArgumentException`.
  - `LedgerHasherTest`: a fixed CREATE event (all ids fixed, `occurredAt`
    `2026-12-13T10:15:30.123456789Z`) hashes to a pinned hex value — compute it once with an
    independent tool (`printf '<canonical>' | sha256sum`) and paste both the canonical string and
    the hash into the test; reordering `prevHashes`/`assets` in the input gives the same hash;
    changing one payload character changes it; `truncate` drops the nanoseconds `789`.
- [ ] **Step 2: Run** `./gradlew :services:provenance:test --tests '*CanonicalJson*' --tests '*LedgerHasher*'` — FAIL.
- [ ] **Step 3: Implement.**
- [ ] **Step 4: Run** — PASS.
- [ ] **Step 5: Commit** `feat(provenance): hash ledger events over RFC 8785 canonical JSON`.

### Task 5: Asset aggregate and the ledger appender

**Files:**
- Create (package `...provenance.asset`): `Asset.java`, `AssetStatus.java`, `MeasureUnit.java`,
  `Material.java`, `AssetRepository.java`, `AssetStateException.java`
- Create (package `...provenance.ledger`): `LedgerAppender.java`, `LedgerEntry.java`
- Test: `AssetTest.java`, `LedgerAppenderIT.java`

**Interfaces:**
- Produces:
  - `enum AssetStatus { ACTIVE, IN_TRANSIT, CONSUMED }`; `enum MeasureUnit` with codes above and
    `static MeasureUnit of(String code)` (400 on unknown); `final class Material { static String
    normalise(String raw) }` (400 `validation-failed` on bad code).
  - `Asset` (Spring Data JDBC, `@Version`): `static Asset create(UUID id, String material,
    BigDecimal quantity, MeasureUnit unit, String holder, UUID siteId, Instant now)`;
    `void ship(String actor, String to)`, `void receive(String actor, UUID siteId)`,
    `void cancelShipment(String actor)`, `void consume(String actor)`,
    `void advanceHead(String hash)`; getters. Rule violations throw
    `AssetStateException(String errorType, String detail)` (a `ConflictException`) with types
    `asset-not-active`, `not-holder`, `not-consignee`; ship to self → 400.
  - `AssetRepository extends CrudRepository<Asset, UUID>` with
    `@Query("SELECT * FROM asset WHERE id = :id FOR UPDATE") Optional<Asset> lockById(UUID id)`.
  - `record LedgerEntry(HashedEvent event, String hash, String requestHash, String actorUser,
    List<Edge> edges)` with `record Edge(UUID parent, UUID child)`.
  - `LedgerAppender.append(LedgerEntry entry): void` — `@Transactional(propagation = MANDATORY)`;
    inserts `ledger_event` (payload as jsonb, `prev_hashes` as text[]), one `ledger_event_asset`
    row per asset ref, one `lineage_edge` per edge.

- [ ] **Step 1: Write the failing tests**
  - `AssetTest`: ship → IN_TRANSIT with `consignedTo`; ship by non-holder → `not-holder`; ship
    while IN_TRANSIT → `asset-not-active`; receive by consignee → ACTIVE, holder = receiver,
    `siteId` updated, `consignedTo` null; receive by third party → `not-consignee`; cancel by
    sender → ACTIVE; cancel by consignee → `not-holder`; consume twice → `asset-not-active`.
  - `LedgerAppenderIT extends ProvenanceIT`: append a TRANSFORM entry (2 inputs, 1 output, 2 edges)
    inside a `TransactionTemplate`; rows exist with the right roles, `prev_hashes` round-trips as a
    sorted list, `seq` increases; calling `append` outside a transaction →
    `IllegalTransactionStateException`.
- [ ] **Step 2: Run** `./gradlew :services:provenance:test --tests '*AssetTest' --tests '*LedgerAppenderIT'` — FAIL.
- [ ] **Step 3: Implement.**
- [ ] **Step 4: Run** — PASS.
- [ ] **Step 5: Commit** `feat(provenance): add asset state machine and ledger appender`.

### Task 6: Create, ship, receive, cancel — with idempotent replay

**Files:**
- Create (package `...provenance.asset`): `AssetCommands.java` (facade, not transactional),
  `AssetLedgerWriter.java` (`@Transactional` methods), `commands/CreateAsset.java`,
  `commands/ShipAsset.java`, `commands/ReceiveAsset.java`, `commands/CancelShipment.java`,
  `LedgerWriteResult.java`, `RequestReplay.java`, `web/AssetCommandController.java`,
  `web/` request records
- Create (package `...provenance.ethics`): `EthicalSubject.java` only (aspect comes in Task 8)
- Test: `AssetCommandsIT.java`, `IdempotencyIT.java`, `ShipReceiveRaceIT.java`

**Interfaces:**
- Produces:
  - `interface EthicalSubject { String actorSupplierId(); Set<String> materials(); @Nullable UUID siteId(); }`
    — implemented by every command record except `CancelShipment`.
  - Commands (records; `actorSupplierId` + `actorUser` come from `CurrentUser`, never the body):
    `CreateAsset(UUID requestId, String actorSupplierId, String actorUser, String material,
    BigDecimal quantity, MeasureUnit unit, UUID siteId)`; `ShipAsset(UUID requestId, …, UUID assetId,
    String material, String to, UUID siteId)`; `ReceiveAsset(UUID requestId, …, UUID assetId, String
    material, UUID siteId)`; `CancelShipment(UUID requestId, …, UUID assetId, String reason)`.
    The facade fills `material` for ship/receive by reading the asset (unlocked) before calling the
    writer, so the aspect never touches the DB.
  - `record LedgerWriteResult(UUID eventId, LedgerType type, String hash, boolean replayed,
    List<AssetView> assets)`; `record AssetView(UUID id, AssetRole role, String material, BigDecimal
    quantity, String unit, AssetStatus status, String holderSupplierId, @Nullable String consignedTo)`.
  - `AssetCommands.create(CurrentUser, CreateAssetRequest)`, `.ship(CurrentUser, UUID, ShipRequest)`,
    `.receive(…)`, `.cancel(…)`: each requires role `SUPPLIER` with a `supplierId` (else 403),
    computes `requestHash = sha256(CanonicalJson.bytes(command fields without actorUser))`, then
    `RequestReplay.find(actor, requestId, requestHash)`; on hit returns the stored result with
    `replayed=true`; on hash mismatch → 409 `request-id-reused`; otherwise calls the writer. A
    `DuplicateKeyException` from the writer (race on the unique key) → replay lookup again.
  - `AssetLedgerWriter` methods (`create`, `ship`, `receive`, `cancel`, and `transform` in Task 7):
    lock every touched asset with `lockById` in ascending id order (deadlock-free), apply the
    `Asset` transition, collect `prevHashes` = locked assets' `headHash` before the change, build
    the `HashedEvent` (`occurredAt = LedgerHasher.truncate(clock.instant())`, payload per type:
    CREATE `{material, quantity, unit}` with quantity as `toPlainString()`; SHIP `{to}`; RECEIVE
    `{}`; CANCEL_SHIPMENT `{reason}`), hash it, `advanceHead` on every touched asset, save assets,
    `append`, publish `LedgerEventRecorded` via `ApplicationEventPublisher` (not yet externalized).
  - REST (all `POST`, JSON body, `requestId` required UUID): `/api/provenance/assets` → 201 (200 on
    replay); `/api/provenance/assets/{id}/shipments` `{requestId, to, siteId}`;
    `/api/provenance/assets/{id}/receipt` `{requestId, siteId}`;
    `/api/provenance/assets/{id}/shipments/cancel` `{requestId, reason (1..500)}` → 200. Body =
    `LedgerWriteResult`. Officer/auditor → 403.
  - Domain event `ledger.events.LedgerEventRecorded(UUID eventId, Instant occurredAt, LedgerType
    type, String actorSupplierId, @Nullable UUID siteId, List<AssetView> assets, @Nullable String
    consignedTo, String hash, List<String> prevHashes)`; Task 10 adds `@Externalized`.

- [ ] **Step 1: Write the failing tests** (all `extends ProvenanceIT`; Task 8's aspect is absent so
  no stubs needed yet)
  - `AssetCommandsIT`: create → 201, status ACTIVE, `prevHashes` empty in DB; ship to SUP-002 →
    IN_TRANSIT; SUP-003 receive → 409 `not-consignee`; SUP-002 receive at its site → ACTIVE, holder
    SUP-002, and that event's `prev_hashes` = `[hash of the ship event]`; cancel after receive →
    409; officer create → 403; unknown asset → 404; `quantity: 0` → 400; `unit: "lbs"` → 400;
    `material: "cotton"` stored as `COTTON`.
  - `IdempotencyIT`: same `requestId` + body twice → second is 200 with the same `eventId` and
    asset id, `replayed: true`, one `ledger_event` row; same id + different quantity → 409
    `request-id-reused`; SUP-002 reusing SUP-001's `requestId` → 201 (ids are per supplier); 8
    threads posting the same request concurrently → one row, all responses carry the same `eventId`.
  - `ShipReceiveRaceIT`: 20 rounds of {sender cancel ‖ consignee receive} on a fresh shipment, run
    with a `CountDownLatch`; each round exactly one 200 and one 409, and the asset's events form a
    chain (each `prev_hashes` = `[previous event hash]`).
- [ ] **Step 2: Run** `./gradlew :services:provenance:test --tests '*AssetCommandsIT' --tests '*IdempotencyIT' --tests '*ShipReceiveRaceIT'` — FAIL.
- [ ] **Step 3: Implement.**
- [ ] **Step 4: Run** — PASS.
- [ ] **Step 5: Commit** `feat(provenance): record create, ship, receive and cancel in the ledger`.

### Task 7: N→M transformations

**Files:**
- Create: `asset/commands/TransformAssets.java`, `asset/web/TransformRequest.java`
- Modify: `AssetCommands.java`, `AssetLedgerWriter.java`, `AssetCommandController.java`
- Test: `TransformIT.java`

**Interfaces:**
- Produces: `POST /api/provenance/transformations` `{requestId, siteId, inputs: [uuid] (1..20,
  distinct), outputs: [{material, quantity, unit}] (1..20)}` → 201 `LedgerWriteResult` with inputs
  (role INPUT, now CONSUMED) and outputs (role OUTPUT, ACTIVE, held by actor at `siteId`).
  `TransformAssets(UUID requestId, actor…, UUID siteId, List<UUID> inputs, List<OutputSpec> outputs)`
  implements `EthicalSubject` with `materials()` = distinct output materials (> 5 → 400).
  Output ids are generated in the writer; payload `{outputs: [{assetId, material, quantity, unit}]}`
  in request order; `prevHashes` = inputs' heads; edges = inputs × outputs; every output's
  `head_hash` = this event's hash.

- [ ] **Step 1: Write the failing tests** — `TransformIT`: 2 COTTON inputs → 1 YARN + 1 COTTON
  leftover: 201, inputs CONSUMED, 4 `lineage_edge` rows, event `prev_hashes` = both inputs' heads
  (sorted); an input held by someone else → 409 `not-holder` and nothing written (input still
  ACTIVE, no edges); an IN_TRANSIT input → 409 `asset-not-active`; duplicate input id → 400;
  6 distinct output materials → 400; replaying the request returns the same output ids.
- [ ] **Step 2: Run** `./gradlew :services:provenance:test --tests '*TransformIT'` — FAIL.
- [ ] **Step 3: Implement.**
- [ ] **Step 4: Run** — PASS.
- [ ] **Step 5: Commit** `feat(provenance): record N-to-M transformations with lineage edges`.

### Task 8: `@EthicalCheck`, the supplier client and failing closed

**Files:**
- Create (package `...provenance.ethics`): `EthicalCheck.java`, `EthicalCheckAspect.java`,
  `SupplierEligibilityClient.java` (`@HttpExchange`), `Eligibility.java` (provenance's copy of the
  response shape), `EligibilityGate.java`, `ComplianceViolationException.java`,
  `SupplierUnavailableException.java`, `SupplierClientConfig.java`
- Modify: `AssetLedgerWriter.java` (annotate `create`, `ship`, `receive`, `transform` with
  `@EthicalCheck`; **not** `cancel`), `application.yml` (client registration `esp-provenance`,
  `client_credentials`, token-uri `${ESP_SECURITY_TOKEN_URI:http://keycloak:8080/realms/esp/protocol/openid-connect/token}`,
  client secret `${PROVENANCE_CLIENT_SECRET:}`; `esp.supplier.url: ${SUPPLIER_URL:http://supplier:8080}`;
  timeouts; `resilience4j.circuitbreaker.instances.supplier` with sliding window 10, failure rate
  50 %, wait in open state 10 s, minimum calls 5)
- Test: `EligibilityGateTest.java` (unit, stub client), `EthicalCheckIT.java`, `ProvenanceIT.java`
  (helpers already exist)

**Interfaces:**
- Produces:
  - `@Target(METHOD) @Retention(RUNTIME) @interface EthicalCheck {}`.
  - `EthicalCheckAspect` `@Aspect @Order(Ordered.HIGHEST_PRECEDENCE)` (must run **outside**
    `@Transactional`) — `@Before("@annotation(EthicalCheck)")`: finds the single argument
    implementing `EthicalSubject` (none → `IllegalStateException`), calls
    `EligibilityGate.require(subject)`.
  - `EligibilityGate.require(EthicalSubject s): void` — one call per material, run in parallel on a
    virtual-thread executor, each wrapped in `CircuitBreakerFactory.create("supplier").run(…)`;
    merges every failing `reasons` (deduplicated, sorted) into one
    `ComplianceViolationException(List<String> reasons)` → 422; supplier 404 → reason
    `UNKNOWN_SUPPLIER`; any timeout/IO error/5xx/`CallNotPermittedException` →
    `SupplierUnavailableException` → 503 `supplier-unavailable` + `Retry-After: 5`. Decides on
    `eligible`/`reasons` only, never on `certificates`.
  - `SupplierEligibilityClient.check(String supplierId, String material, UUID site): Eligibility`
    → `GET /api/suppliers/{id}/eligibility?material=&site=`, `RestClient` with
    `OAuth2ClientHttpRequestInterceptor` (registration `esp-provenance`) and the configured timeouts.
  - Exception handlers for the two exceptions live in `web/` with
    `@Order(Ordered.HIGHEST_PRECEDENCE)` (like `ConcurrencyAdvice`).

- [ ] **Step 1: Write the failing tests**
  - `EligibilityGateTest`: two materials, one ineligible with `[NO_VALID_CERTIFICATE_FOR_MATERIAL]`,
    one with `[SITE_NOT_OWNED]` → one exception with both reasons; eligible response with empty
    `certificates` → passes (decides on `eligible`); client throws `HttpClientErrorException.NotFound`
    → `UNKNOWN_SUPPLIER`.
  - `EthicalCheckIT extends ProvenanceIT` (WireMock): `stubEligible` → create 201 and the WireMock
    request carried `Authorization: Bearer <stub token>` plus `site=<siteId>`; ineligible → 422
    `compliance-violation` with `reasons`, no `ledger_event` row; WireMock fixed delay 3 s → 503 with
    `Retry-After: 5` in under 3 s and no row; 500 response → 503; after 5 consecutive 500s the 6th
    request is 503 **without** reaching WireMock (circuit open; reset the breaker via
    `CircuitBreakerRegistry` in `@AfterEach`); cancel works while WireMock returns 500;
    `replayNeedsNoSupplier`: create once, then make WireMock return 500 and replay → 200
    `replayed: true`; `noConnectionHeldDuringCall`: with Hikari `maximum-pool-size` from the shared
    context, 3 s delay, fire `pool size + 2` creates concurrently → all get 503 (none fail with a
    connection-timeout 500).
  - Update earlier ITs (`AssetCommandsIT`, `IdempotencyIT`, `ShipReceiveRaceIT`, `TransformIT`,
    `LedgerAppenderIT` untouched) to call `stubEligible(...)` in their setup.
- [ ] **Step 2: Run** `./gradlew :services:provenance:test --tests '*EligibilityGate*' --tests '*EthicalCheckIT'` — FAIL.
- [ ] **Step 3: Implement.**
- [ ] **Step 4: Run** `./gradlew :services:provenance:test` — all PASS.
- [ ] **Step 5: Commit** `feat(provenance): gate ledger writes on supplier eligibility, fail closed`.

### Task 9: Reads — asset views, trace, verify, visibility

**Files:**
- Create (package `...provenance.lineage`): `LineageQueries.java`, `LineageGraph.java`,
  `TraceDirection.java`
- Create (package `...provenance.ledger`): `ChainVerifier.java`, `VerifyResult.java`
- Create (package `...provenance.asset`): `AssetQueries.java`, `AssetVisibility.java`,
  `web/AssetQueryController.java`
- Test: `LineageQueriesIT.java`, `ChainVerifierIT.java`, `VisibilityIT.java`, `AssetQueriesIT.java`

**Interfaces:**
- Produces:
  - `LineageQueries.trace(UUID root, TraceDirection dir, int maxDepth): LineageGraph`;
    `record LineageGraph(UUID root, List<Node> nodes, List<Edge> edges)`,
    `Node(UUID id, String material, BigDecimal quantity, String unit, String holderSupplierId,
    AssetStatus status, int depth)`, `Edge(UUID parent, UUID child, UUID eventId)`;
    `LineageQueries.ancestors(UUID root): Set<UUID>` (unbounded depth, for verify). Back trace
    walks child→parent; forward walks parent→child. Query shape (back):
    ```sql
    WITH RECURSIVE walk(asset_id, depth) AS (
        SELECT :root, 0
      UNION ALL
        SELECT e.parent_asset_id, w.depth + 1
        FROM lineage_edge e JOIN walk w ON e.child_asset_id = w.asset_id
        WHERE w.depth < :maxDepth
    ) CYCLE asset_id SET is_cycle USING path
    SELECT asset_id, min(depth) AS depth FROM walk WHERE NOT is_cycle GROUP BY asset_id
    ```
    then one query for the nodes and one for the edges among them.
  - `ChainVerifier.verify(UUID assetId): VerifyResult`; `record VerifyResult(boolean valid, int
    eventsChecked, @Nullable Broken firstBroken)`, `Broken(UUID eventId, String reason)` with reasons
    `HASH_MISMATCH`, `PREV_HASH_MISMATCH`, `HEAD_MISMATCH`. Algorithm: assets = `ancestors(id)` ∪
    `{id}`; events = every `ledger_event` touching them, ordered by `seq`; for each event rebuild
    `HashedEvent` from its stored columns and compare `LedgerHasher.hash` with `hash`; expected
    prev hashes = for each SUBJECT/INPUT asset of the event, the hash of the latest earlier event
    (in this ordered set) touching that asset — sorted list must equal `prev_hashes`; finally each
    asset's `head_hash` = hash of its latest event. First failure by `seq` wins.
  - `AssetVisibility.canSee(CurrentUser, UUID assetId): boolean` — officer: always; supplier: true
    if `asset.holder_supplier_id` or `asset.consigned_to` = them, or any `ledger_event` with
    `actor_supplier_id` = them touched the asset; others false.
  - REST (all GET under `/api/provenance`): `/assets/{id}` → asset + events (newest first: `eventId,
    type, actorSupplierId, siteId, occurredAt, hash, prevHashes, role`); `/assets?holder=&status=
    &material=&page=&size=` (officer: any filter; supplier: `holder` forced to themselves);
    `/assets/{id}/trace?direction=back|forward&maxDepth=` (forward: officer only, else 403;
    maxDepth 1..200 else 400); `/assets/{id}/verify`. Not visible → 404. Auditor → 403.

- [ ] **Step 1: Write the failing tests** (build graphs through the Task 6/7 commands, `stubEligible`)
  - `LineageQueriesIT`: chain cotton → yarn → fabric → 3 garments plus a second cotton feeding the
    yarn; back from a garment reaches both cottons at the right depths with 5 nodes; forward from one
    cotton reaches all 3 garments; `maxDepth=1` from a garment returns only fabric; diamond (one
    input to two outputs merged later) yields each node once.
  - `ChainVerifierIT`: verify on a garment → valid, `eventsChecked` = number of events in its back
    graph; then, as the container superuser, `ALTER TABLE ledger_event DISABLE TRIGGER USER`, edit the
    yarn-transform event's payload, re-enable → garment verify returns `HASH_MISMATCH` on that
    event id; separately replace one `prev_hashes` entry → `PREV_HASH_MISMATCH`; and set an asset's
    `head_hash` to a wrong value (`asset` is mutable) → `HEAD_MISMATCH`. (Each tamper case uses its
    own freshly built chain — the shared DB is never cleaned.)
  - `VisibilityIT`: SUP-003 (never involved) gets 404 on the cotton by id, by trace back and by
    verify; SUP-002 (received cotton, transformed it) sees the cotton and its yarn; SUP-002 forward
    trace → 403, officer forward trace → 200; SUP-004 with consigned-but-not-received asset → 200.
  - `AssetQueriesIT`: list as supplier ignores a `holder=SUP-001` filter from SUP-002 (returns only
    its own); `maxDepth=0` → 400.
- [ ] **Step 2: Run** `./gradlew :services:provenance:test --tests '*Lineage*' --tests '*ChainVerifier*' --tests '*Visibility*' --tests '*AssetQueries*'` — FAIL.
- [ ] **Step 3: Implement.**
- [ ] **Step 4: Run** — PASS. Record `EXPLAIN (ANALYZE, BUFFERS)` of the back-trace query on a
  generated graph of ~5 000 edges (a throwaway test or psql against the IT container) for ADR 0016;
  it must use `lineage_edge_child_asset_id_idx` / the PK index.
- [ ] **Step 5: Commit** `feat(provenance): trace lineage, verify hash chains and scope reads`.

### Task 10: Events to Kafka

**Files:**
- Create (package `...provenance.events`): `EnvelopeMapper.java`, `EventsConfig.java`,
  `package-info.java` (as supplier's)
- Test: `EnvelopeMapperTest.java`, `EventContractTest.java`, `LedgerEventsKafkaIT.java`

**Interfaces:**
- Consumes: `LedgerEventRecorded` (Task 6), `EventTypes.LEDGER_EVENT_RECORDED` (Task 2).
- Produces: `@Externalized("provenance.events.v1::#{actorSupplierId()}")` on
  `LedgerEventRecorded`; topic `provenance.events.v1` (`NewTopic` bean, 3 partitions); envelope
  `eventId` = ledger event id, `occurredAt` = ledger `occurredAt`, `producer = "provenance-service"`,
  `subject = actorSupplierId`, payload per Task 2 schema (quantity as `toPlainString()` string);
  header `esp-event-type`.

- [ ] **Step 1: Write the failing tests** — `EnvelopeMapperTest`: a TRANSFORM event maps to the
  expected payload; `EventContractTest`: the mapped envelope of each `LedgerType` validates with
  `ContractSchemas.validate`; `LedgerEventsKafkaIT extends ProvenanceIT`: create + ship as SUP-001
  → two records with key `SUP-001` on the topic in that order within 30 s, envelope `eventId`s equal
  the ledger ids, both validate against the contract.
- [ ] **Step 2: Run** `./gradlew :services:provenance:test --tests '*Envelope*' --tests '*EventContract*' --tests '*LedgerEventsKafkaIT'` — FAIL.
- [ ] **Step 3: Implement.**
- [ ] **Step 4: Run** `./gradlew :services:provenance:check` — PASS; note the test task time
  (target < 4 min).
- [ ] **Step 5: Commit** `feat(provenance): publish LedgerEventRecorded through the outbox`.

### Task 11: Run it on Compose and kind, realm, gateway, seed and smoke

**Files:**
- Modify: `deploy/keycloak/realm-esp.json` — confidential client `esp-provenance`
  (`serviceAccountsEnabled: true`, `standardFlowEnabled: false`, `directAccessGrantsEnabled: false`,
  secret from an env placeholder `${PROVENANCE_CLIENT_SECRET}` if Keycloak's import supports it —
  verify; else document the dev-only literal in ADR 0018), the `esp-api` audience mapper, service
  account user with realm role `service`; users `supplier.spinning@`, `supplier.weaving@`,
  `supplier.garment@demo.esp` with role `supplier` and `supplier_id` SUP-002, SUP-003, SUP-004
  (same password scheme as `supplier.cotton@`).
- Modify: `.env.example` — append `PROVENANCE_CLIENT_SECRET=` with a generated dev value (append
  with a shell redirect; agents may not read `.env*`), `scripts/kind-secrets.sh` (`SECRET_KEYS` +=
  `PROVENANCE_CLIENT_SECRET`), Compose keycloak env passes it if the placeholder approach is used.
- Create: `deploy/config/provenance.env` (`SPRING_DATASOURCE_URL=jdbc:postgresql://postgres:5432/provenance`,
  `SPRING_DATASOURCE_USERNAME=provenance`, `ESP_KAFKA_REPLICATION_FACTOR=1`,
  `SUPPLIER_URL=http://supplier:8080`)
- Modify: `deploy/compose/compose.services.yaml` (service `provenance`, depends on postgres, kafka,
  keycloak, supplier healthy; `PROVENANCE_DB_PASSWORD`, `PROVENANCE_CLIENT_SECRET`; gateway depends
  on it), `deploy/helm/esp/Chart.yaml` (alias `provenance`) + `values.yaml` (as supplier; `secretEnv:
  [PROVENANCE_DB_PASSWORD, PROVENANCE_CLIENT_SECRET]`, `waitFor` postgres, kafka, keycloak, supplier),
  `deploy/config/gateway.env` (`PROVENANCE_URL`), `Tiltfile` (`SERVICES`), `Makefile` comments,
  `.github/workflows/*.yml` if they list services
- Modify: `services/gateway/.../RouteConfig.java` (`Routes(String supplierUrl, String provenanceUrl)`,
  route `/api/provenance/**`), gateway `application.yml`, gateway route test
- Modify: `scripts/seed-demo.sh` — generalise to four suppliers (SUP-001 Green Valley Cotton Co-op
  FARM, certs COTTON; SUP-002 Deccan Spinning Mills MILL, COTTON+YARN; SUP-003 Coastal Weavers MILL,
  YARN+FABRIC; SUP-004 Indigo Garments FACTORY, FABRIC+GARMENT — GOTS for 002–004), assert ids in
  creation order, then drive the chain with fixed `requestId`s (UUIDv5-style constants in the script):
  SUP-001 creates 2× COTTON 500 kg → ships both to SUP-002 → SUP-002 receives, transforms to YARN
  900 kg + COTTON 40 kg leftover → ships YARN → SUP-003 receives, transforms to FABRIC 2 000 m →
  ships → SUP-004 receives, transforms to GARMENT 1 200 pcs. Replays make reruns no-ops.
- Modify: `scripts/smoke.sh` — after the existing checks: officer back trace from the GARMENT
  reaches both COTTON batches; verify on the GARMENT → `valid: true`; SUP-001 creating SILK → 422
  with `NO_VALID_CERTIFICATE_FOR_MATERIAL` (proves the real client-credentials call works end to
  end); SUP-002 forward trace → 403; a `provenance.LedgerEventRecorded` record on
  `provenance.events.v1`.

- [ ] **Step 1: Token check first** — on Compose, get a client-credentials token for
  `esp-provenance` from `http://keycloak:8080/...` inside the network and decode it: `iss` must equal
  `ESP_SECURITY_ISSUER` (`http://localhost:8180/realms/esp`), `aud` contains `esp-api`, roles
  contain `service`. If `iss` differs, fix via Keycloak hostname settings, not by loosening
  supplier's issuer check.
- [ ] **Step 2: Gateway test** — route test for `/api/provenance/**` (as the supplier one) passes:
  `./gradlew :services:gateway:test`.
- [ ] **Step 3: Compose** — scratch env file + `GATEWAY_HOST_PORT=18080 make up && make smoke`;
  every check OK; run `make seed` a second time → no new ledger rows.
- [ ] **Step 4: Fail-closed drill on Compose** — `docker compose stop supplier`; SUP-001 create via
  the gateway → 503 `supplier-unavailable` with `Retry-After`; `docker compose start supplier`;
  after health, the same request → 201. Record timings for the PR description.
- [ ] **Step 5: kind** — `make kind-deploy` then `make kind-smoke`; provenance pod 0 restarts;
  `make chart-check`; `tilt ci`.
- [ ] **Step 6: Commit** `feat(deploy): run provenance on Compose and kind`,
  `feat(gateway): route /api/provenance`, `feat(keycloak): add provenance client and demo suppliers`,
  `test(smoke): cover lineage, verify and the eligibility gate`.

### Task 12: ADRs and docs

**Files:**
- Create: `docs/adr/0015-provenance-ledger-hash-chain.md` (approach A vs event sourcing vs
  ledger-only; per-asset DAG chain; JCS; append-only triggers and what they don't stop — a
  superuser — which is what verify detects; idempotency key in the body),
  `docs/adr/0016-lineage-recursive-ctes.md` (vs Neo4j / Apache AGE; `CYCLE` + depth cap; the
  EXPLAIN from Task 9), `docs/adr/0017-ethical-check-fails-closed.md` (sync call vs local
  projection; aspect order before the transaction; circuit breaker + timeouts, no retry; the
  check-to-commit window; parallel per-material calls; why Spring Cloud CircuitBreaker and not
  Framework 7 resilience), `docs/adr/0018-service-to-service-client-credentials.md` (Keycloak
  service account, `service` role, audience, secret handling)
- Modify: `docs/adr/README.md`, `docs/architecture/overview.md` (provenance modules, write flow
  with the eligibility call, events), `README.md` (phase 2b: endpoints, `make seed` chain, demo
  trace/verify curl lines), spec `2026-12-13-phase-2b-provenance-design.md` §5.1 (TRUNCATE
  trigger instead of revoke), parent spec §10a "Repo start and branching" (PR per phase into
  `main`; `rebuild` obsolete)
- [ ] **Step 1: Write** the ADRs in the `0000-template.md` format and update the docs.
- [ ] **Step 2: Check** every ADR is linked from `docs/adr/README.md` and README make targets exist.
- [ ] **Step 3: Run** `./gradlew check` once for the whole repo; record its time for the PR.
- [ ] **Step 4: Commit** `docs: record ledger, lineage, ethical-check and service-auth decisions`.

---

## After the plan

- Update memory `phase-1-deferred`: the three 2b items are closed (eligible/reasons in Task 8,
  service-account client in Task 11, 409 advice in Task 3).
- Write the PR description with the fail-closed drill (Task 11 Step 4), smoke results on Compose
  and kind, and test time.
- Plan 2c (screens) after merge: mockups first; needs the provenance read APIs from Task 9.
