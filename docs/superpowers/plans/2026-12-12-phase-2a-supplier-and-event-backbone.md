# Phase 2a — Supplier Domain + Event Backbone Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** `supplier-service` becomes a real domain service: officers onboard suppliers, suppliers
keep sites and submit certificates, officers verify them, trust score moves only through domain
events, and every domain event reaches Kafka through a transactional outbox in a versioned,
schema-checked envelope. `GET /eligibility` is ready for provenance (phase 2b) to call.

**Architecture:** Spring Data JDBC aggregates (`Supplier` with its `Site`s, `Certificate`) in
Spring Modulith application modules inside the supplier service. Domain events are published
in-process with `ApplicationEventPublisher`; Spring Modulith 2.2 in `externalization.mode=outbox`
hands `@Externalized` events to the Namastack JDBC outbox (same transaction, strict per-key
ordering, retries) and on to Kafka topic `supplier.events.v1`, keyed by supplier id, wrapped in
the envelope defined in the new `libs/contracts` module.

**Tech Stack:** Java 25, Spring Boot 4.2.0, Spring Data JDBC, Flyway, Spring Modulith 2.2.0
(events-api, events-kafka, starter-namastack), Namastack Outbox 2.0 (JDBC), Spring Kafka,
networknt json-schema-validator 3.0.x, springdoc-openapi 3.2.x, Testcontainers 2 (Postgres,
Kafka), Strimzi/Compose Kafka.

**Spec:** `docs/superpowers/specs/2026-12-12-provenance-platform-rebuild-design.md`
(phase 2 = §10 item 2; also §5, §6.1–6.6, §7, §10a). Phase 2 is split into three PRs, agreed
with the owner on 2026-12-12: **2a** (this plan), **2b** provenance (assets, N→M, hash-chained
ledger, trace, `@EthicalCheck`), **2c** screens (mockups first, then React app).

## Global Constraints

- Branch `feat/phase-2a-supplier-events` cut from `main`; the owner opens and merges the PR into
  `main`. Individual conventional commits, no squash, subject ≤ 72 chars, no AI attribution.
- Persistence is **Spring Data JDBC** (owner decision): no JPA/Hibernate on the classpath.
  Hand-written SQL through `JdbcClient` where a derived query does not fit.
- Flyway owns every table, including the Modulith and Namastack ones: set
  `spring.modulith.events.jdbc.schema-initialization.enabled=false` and Namastack's schema
  initialisation off; copy their DDL from the exact jar versions into migrations.
- Spring Boot 4 uses **Jackson 3** (`tools.jackson.*`). Use it; don't add Jackson 2.
- Pin versions only in `gradle/libs.versions.toml`: `spring-modulith = "2.2.0"` (BOM; it manages
  Namastack), `json-schema-validator = "3.0.9"`, `springdoc = "3.2.1"`. Check each on Maven
  Central first; if a newer patch exists, use it. Use context7 for the Modulith externalization,
  Namastack, json-schema-validator 3.x and Spring Framework 7 `@Retryable` APIs before writing
  code against them.
- Supplier id is a readable business code `SUP-` + 3+ digits (`SUP-001`), from Postgres sequence
  `supplier_code_seq`; it is the value Keycloak puts in the `supplier_id` claim.
- Country is ISO 3166-1 alpha-2 (`IN`, `BD`); material codes match `^[A-Z][A-Z_]{1,31}$` and are
  normalised to upper case on input (`cotton` → `COTTON`).
- Trust score: integer 0–100, new suppliers start at **70**; auto-ban when it drops **below 40**;
  certificate expiry changes it by **−10**. Clients can never set it.
- Errors are RFC 9457 problem+json through `PlatformException` subclasses. Status codes: 400
  validation, 403 not your supplier / wrong role, 404 unknown id, 409 illegal state transition or
  duplicate, 503 dependency down.
- Kafka topic `supplier.events.v1`: 3 partitions, replication from env
  `ESP_KAFKA_REPLICATION_FACTOR` (default 1), key = supplier id, created by a `NewTopic` bean.
- Every task that changes runtime behaviour keeps `./gradlew check` green; Task 10 re-proves
  Compose and kind.
- Comments one line, explain why. Each significant decision gets an ADR (Task 11).

## Review Focus

1. **Kafka down when a supplier is approved** — the HTTP call still succeeds, the event sits in
   the outbox and reaches Kafka once the broker is back, exactly in order. Pinned in Task 6
   (`OutboxResilienceIT`).
2. **Two trust-score changes for one supplier at the same moment** (two certificates expire in
   the same job run) — both apply, the score is 50, history has two rows, no lost update.
   Pinned in Task 8 (`TrustScoreConcurrencyIT`).
3. **A supplier user acting on another supplier's id** (IDOR: `SUP-001` user calls
   `/api/suppliers/SUP-002/sites`) — 403 problem+json, nothing written. Pinned in Tasks 5 and 7.
4. **Repeated or out-of-order lifecycle commands** (approve twice, approve a banned supplier,
   verify an already verified certificate) — 409 problem+json and no second event. Pinned in
   Tasks 4, 5 and 7.
5. **Eligibility edge inputs** (unknown supplier, lower-case material, certificate whose
   `validTo` is today, pending supplier) — 404 / normalised / still valid through today UTC /
   not eligible with a reason. Pinned in Task 9.

---

### Task 1: Close the phase-1 starter gaps

**Files:**
- Modify: `libs/platform-starter/src/main/java/com/ethicalsource/platform/web/PlatformExceptionHandler.java`
- Modify: `libs/platform-starter/src/main/java/com/ethicalsource/platform/security/CurrentUserArgumentResolver.java`
- Test: `libs/platform-starter/src/test/java/com/ethicalsource/platform/web/PlatformExceptionHandlerTest.java`,
  `.../security/CurrentUserArgumentResolverTest.java` (new), `.../security/PlatformSecurityHttpTest.java` (new)

**Interfaces:**
- Produces: `PlatformExceptionHandler` annotated `@Order(Ordered.LOWEST_PRECEDENCE)` so a
  service's own `@RestControllerAdvice` wins.

- [ ] **Step 1: Write the failing tests**
  - `PlatformExceptionHandlerTest.serviceAdviceTakesPrecedence`: a test `@RestControllerAdvice`
    handling `IllegalArgumentException` → 418; the controller throws it; expect 418, not 500.
  - `CurrentUserArgumentResolverTest.nonJwtPrincipalIsUnauthenticated`: with a
    `UsernamePasswordAuthenticationToken` in the context, `resolveArgument` throws
    `AuthenticationCredentialsNotFoundException` (so the entry point answers 401, not 500).
  - `PlatformSecurityHttpTest` (MockMvc + WireMock JWKS, RSA key signed tokens, as in
    `PlatformJwksOutageTest`):
    `wrongAudienceIs401` (aud `other-api` → 401 problem+json),
    `publicPathNeedsNoToken` (`esp.security.public-paths=/public/**` → 200 without token),
    `malformedRealmAccessIsIgnored` (`realm_access: "x"` → 200, roles `[]`),
    `numericSupplierIdIsStringified` (`supplier_id: 42` as a number → 200, `supplierId` `"42"`).
    These HTTP cases are coverage for behaviour that already exists; they may pass at once.
- [ ] **Step 2: Run** `./gradlew :libs:platform-starter:test` — expect
  `serviceAdviceTakesPrecedence` and `nonJwtPrincipalIsUnauthenticated` to FAIL.
- [ ] **Step 3: Implement** the `@Order` annotation and the resolver change (throw
  `AuthenticationCredentialsNotFoundException("No JWT principal")`).
- [ ] **Step 4: Run** `./gradlew :libs:platform-starter:test` — all PASS.
- [ ] **Step 5: Commit** `fix(starter): let service advice win and 401 on non-JWT principals`
  and `test(starter): cover audience, public paths and malformed claims over HTTP`.

### Task 2: Access rules and the `SERVICE` role in the starter

**Files:**
- Modify: `libs/platform-starter/src/main/java/com/ethicalsource/platform/security/Role.java`,
  `CurrentUser.java`
- Create: `libs/platform-starter/src/main/java/com/ethicalsource/platform/web/ForbiddenException.java`,
  `NotFoundException.java`, `ConflictException.java`
- Modify: `deploy/keycloak/realm-esp.json` (add realm role `service`, no users)
- Test: `.../security/CurrentUserTest.java` (new), `.../web/PlatformExceptionHandlerTest.java`

**Interfaces:**
- Produces:
  - `Role.SERVICE` (claim `service`) — granted to service-account clients in 2b.
  - `CurrentUser.requireAny(Role... roles): void` — throws `ForbiddenException` unless the user
    has one of them.
  - `CurrentUser.requireSupplierOrAny(String supplierId, Role... roles): void` — passes if the
    user has one of `roles`, or has `Role.SUPPLIER` and `supplierId.equals(this.supplierId)`.
  - `ForbiddenException(String detail)` → 403, type `forbidden`;
    `NotFoundException(String detail)` → 404, type `not-found`;
    `ConflictException(String errorType, String detail)` → 409 with a caller-chosen type
    (e.g. `illegal-state-transition`, `duplicate`).

- [ ] **Step 1: Write the failing tests** — `CurrentUserTest`: officer passes
  `requireAny(OFFICER)`; supplier `SUP-001` passes `requireSupplierOrAny("SUP-001", OFFICER)`
  and fails `requireSupplierOrAny("SUP-002", OFFICER)` with `ForbiddenException`; a supplier
  with null `supplierId` fails; auditor fails `requireAny(OFFICER)`. Handler test: each new
  exception maps to its status and `type` URI `https://errors.ethicalsource.dev/<type>`.
- [ ] **Step 2: Run** `./gradlew :libs:platform-starter:test` — FAIL (types missing).
- [ ] **Step 3: Implement** the role, the two methods and the three exceptions; add the
  `service` realm role to the realm JSON.
- [ ] **Step 4: Run** `./gradlew :libs:platform-starter:test` — PASS.
- [ ] **Step 5: Commit** `feat(starter): add ownership checks, 403/404/409 problems and SERVICE role`.

### Task 3: `libs/contracts` — event envelope and JSON Schemas

**Files:**
- Create: `libs/contracts/build.gradle.kts` (plugin `esp.java-conventions`, deps: Jackson 3
  databind via the Boot BOM, `json-schema-validator`; test: JUnit, AssertJ)
- Modify: `settings.gradle.kts` (add `libs:contracts`), `gradle/libs.versions.toml`
- Create: `libs/contracts/src/main/java/com/ethicalsource/contracts/EventEnvelope.java`,
  `EventTypes.java`, `ContractSchemas.java`
- Create: `libs/contracts/src/main/resources/schemas/envelope.v1.json` and one payload schema per
  event: `supplier.SupplierRegistered.v1.json`, `supplier.SupplierApproved.v1.json`,
  `supplier.SupplierRejected.v1.json`, `supplier.SupplierBanned.v1.json`,
  `supplier.SupplierReinstated.v1.json`, `supplier.TrustScoreChanged.v1.json`,
  `supplier.CertificateVerified.v1.json`, `supplier.CertificateExpired.v1.json`
- Test: `libs/contracts/src/test/java/com/ethicalsource/contracts/ContractSchemasTest.java`,
  samples under `src/test/resources/samples/`

**Interfaces:**
- Produces:
  - `record EventEnvelope<T>(UUID eventId, String type, int version, Instant occurredAt,
    @Nullable String traceparent, String producer, String subject, T payload)` — `type` like
    `supplier.SupplierApproved`, `subject` is the aggregate id (also the Kafka key).
  - `EventTypes` — string constants for every type above.
  - `ContractSchemas.validate(String type, int version, JsonNode envelope): List<String>` —
    validates the envelope schema, then the payload against `<type>.v<version>.json`; returns
    error messages, empty when valid; throws `IllegalArgumentException` for an unknown
    type/version.
  - Payload fields (all required unless noted; ids are strings, times ISO-8601 UTC):
    SupplierRegistered `{supplierId, name, country}`; SupplierApproved `{supplierId}`;
    SupplierRejected `{supplierId, reason}`; SupplierBanned `{supplierId, reason,
    automatic: boolean}`; SupplierReinstated `{supplierId, reason}`; TrustScoreChanged
    `{supplierId, previousScore, newScore, reason, cause}` where `cause` ∈
    `CERTIFICATE_EXPIRED|AUDIT_CLOSED|RULE_VIOLATED`; CertificateVerified `{certificateId,
    supplierId, standard, materials[], validFrom, validTo}` (dates `YYYY-MM-DD`);
    CertificateExpired `{certificateId, supplierId, standard, validTo}`.
  - Schemas set `additionalProperties: false` on payloads (producers can't leak fields
    silently); the envelope allows none either.

- [ ] **Step 1: Write the failing tests** — `ContractSchemasTest`: every sample in
  `samples/` validates with no errors (parameterised over the files); a SupplierApproved
  envelope missing `eventId` returns an error naming `eventId`; an extra payload field returns
  an error; `version: 2` throws `IllegalArgumentException`; every constant in `EventTypes` has
  a schema file (reflection over the constants).
- [ ] **Step 2: Run** `./gradlew :libs:contracts:test` — FAIL.
- [ ] **Step 3: Implement** the record, constants, schemas (draft 2020-12) and
  `ContractSchemas` (load schemas from the classpath once, cache per type+version).
- [ ] **Step 4: Run** `./gradlew :libs:contracts:test` — PASS.
- [ ] **Step 5: Commit** `feat(contracts): add versioned event envelope and supplier event schemas`.

### Task 4: Supplier aggregate and persistence

**Files:**
- Modify: `services/supplier/build.gradle.kts` (swap `starter-jdbc` for
  `spring-boot-starter-data-jdbc`)
- Create: `services/supplier/src/main/resources/db/migration/V1__suppliers.sql` (delete `.gitkeep`)
- Create (package `com.ethicalsource.supplier.supplier`): `Supplier.java`, `Site.java`,
  `SupplierStatus.java`, `SupplierRepository.java`, `SupplierCodes.java`,
  `events/SupplierRegistered.java`, `SupplierApproved.java`, `SupplierRejected.java`,
  `SupplierBanned.java`, `SupplierReinstated.java`
- Test: `services/supplier/src/test/java/com/ethicalsource/supplier/supplier/SupplierTest.java`,
  `SupplierRepositoryIT.java`

**Interfaces:**
- Consumes: `ConflictException` (Task 2).
- Produces:
  - Table `supplier(id varchar(16) pk, name, country char(2), contact_email, status,
    trust_score int check 0..100, banned_reason, created_at, updated_at, version bigint)`,
    `site(id uuid pk, supplier_id fk, name, kind, latitude numeric(9,6) check -90..90,
    longitude numeric(9,6) check -180..180)`, sequence `supplier_code_seq`.
  - `enum SupplierStatus { PENDING, APPROVED, REJECTED, BANNED }`.
  - `Supplier` aggregate root (`@Version Long version`, null = new): factory
    `Supplier.register(String id, String name, String country, String contactEmail)` (status
    PENDING, score 70); commands `approve()`, `reject(String reason)`, `ban(String reason,
    boolean automatic)`, `reinstate(String reason)` (BANNED → APPROVED),
    `updateProfile(String name, String contactEmail)`, `addSite(...) : Site`,
    `updateSite(UUID, ...)`, `removeSite(UUID)`.
    Every command that changes state registers its event on the aggregate
    (`@DomainEvents`/`@AfterDomainEventPublication`, so `repository.save` publishes them).
    Illegal transitions throw `ConflictException("illegal-state-transition", ...)`.
  - Every domain event record (here and in Tasks 7–8) starts with `UUID eventId, Instant
    occurredAt`, set when the event is created; the envelope reuses both, so an outbox retry
    re-sends the same `eventId` and consumers can deduplicate.
  - Allowed transitions: PENDING→APPROVED, PENDING→REJECTED, APPROVED→BANNED, BANNED→APPROVED
    (reinstate). Nothing else.
  - `enum SiteKind { FARM, MILL, FACTORY, WAREHOUSE, OTHER }`.
  - `SupplierCodes.next(): String` — `nextval('supplier_code_seq')` formatted `SUP-%03d`.

- [ ] **Step 1: Write the failing tests**
  - `SupplierTest` (plain unit): register → PENDING, score 70, one `SupplierRegistered` event;
    approve twice → second throws `ConflictException` and no second event; ban a PENDING
    supplier → conflict; reinstate a BANNED supplier → APPROVED + `SupplierReinstated`;
    `addSite` with latitude 91 → `IllegalArgumentException`.
  - `SupplierRepositoryIT` (Testcontainers Postgres 18 via `@DataJdbcTest` +
    `@AutoConfigureTestDatabase(replace = NONE)`): save then load with two sites round-trips;
    `SupplierCodes.next()` gives `SUP-001` then `SUP-002` on a fresh DB; two copies loaded at
    version 1, both modified, second save → `OptimisticLockingFailureException`.
- [ ] **Step 2: Run** `./gradlew :services:supplier:test --tests '*Supplier*'` — FAIL.
- [ ] **Step 3: Implement** the migration, aggregate, repository (`ListCrudRepository<Supplier,
  String>` + `PagingAndSortingRepository`), and `SupplierCodes` (`JdbcClient`).
- [ ] **Step 4: Run** the same command — PASS; then `./gradlew :services:supplier:check`.
- [ ] **Step 5: Commit** `feat(supplier): add supplier aggregate with sites and lifecycle`.

### Task 5: Supplier onboarding API

**Files:**
- Create (package `com.ethicalsource.supplier.supplier.web`): `SupplierController.java`,
  `SiteController.java`, request/response records `CreateSupplierRequest`,
  `UpdateProfileRequest`, `ReasonRequest`, `SiteRequest`, `SupplierResponse`, `SiteResponse`,
  `SupplierSummary`
- Create: `com.ethicalsource.supplier.supplier.SupplierService.java`
- Modify: `services/supplier/build.gradle.kts` (+ `springdoc-openapi-starter-webmvc-api`),
  `application.yml` (`springdoc.api-docs.path=/api/suppliers/v3/api-docs`, so it routes through
  the gateway's existing `/api/suppliers/**` route; add it to `esp.security.public-paths`)
- Test: `.../supplier/web/SupplierControllerTest.java` (`@WebMvcTest`),
  `.../supplier/SupplierApiIT.java` (full context, Postgres container, `jwt()` tokens)

**Interfaces:**
- Consumes: `CurrentUser.requireAny/requireSupplierOrAny`, exceptions (Task 2); `Supplier`,
  `SupplierRepository`, `SupplierCodes` (Task 4).
- Produces (all under `/api/suppliers`, JSON; roles in brackets):
  - `POST /` [OFFICER] `{name, country, contactEmail}` → 201 + `Location`, body `SupplierResponse`.
  - `GET /?status=&q=&page=&size=` [OFFICER, AUDITOR] → page of `SupplierSummary
    {id, name, country, status, trustScore}`; `q` is a case-insensitive name contains; size ≤ 100.
  - `GET /{id}` [OFFICER, AUDITOR, owning SUPPLIER] → `SupplierResponse {id, name, country,
    contactEmail, status, trustScore, bannedReason, sites[], version}`.
  - `POST /{id}/approve` [OFFICER]; `POST /{id}/reject|ban|reinstate` [OFFICER] body
    `{reason}` (1–500 chars) → 200 `SupplierResponse`.
  - `PUT /{id}/profile` [OFFICER, owning SUPPLIER] `{name, contactEmail}`.
  - `POST /{id}/sites` → 201 `SiteResponse {id, name, kind, latitude, longitude}`;
    `PUT /{id}/sites/{siteId}`; `DELETE /{id}/sites/{siteId}` → 204 [OFFICER, owning SUPPLIER].
  - `SupplierService` methods mirror the endpoints, each `@Transactional`, taking
    `CurrentUser` first and checking access before loading.
  - Validation: name 2–120 chars, country `^[A-Z]{2}$`, email `@Email`, coordinates in range.

- [ ] **Step 1: Write the failing tests**
  - `SupplierControllerTest`: officer create → 201 with `Location: /api/suppliers/SUP-…`;
    country `india` → 400 problem with `errors[0].field = country`; supplier role create → 403
    problem+json; size=500 → 400.
  - `SupplierApiIT`: officer creates, approves → status APPROVED; approve again → 409 type
    `illegal-state-transition`; supplier `SUP-001` token reads `SUP-001` → 200 and `SUP-002` →
    403; supplier `SUP-001` POSTs a site to `SUP-002` → 403 and `site` table unchanged;
    `GET /SUP-999` → 404; auditor list → 200, auditor approve → 403; `/api/suppliers/me` still
    works; `GET /api/suppliers/v3/api-docs` without a token → 200 JSON.
- [ ] **Step 2: Run** `./gradlew :services:supplier:test` — new tests FAIL.
- [ ] **Step 3: Implement** controllers, service, DTOs, springdoc config.
- [ ] **Step 4: Run** `./gradlew :services:supplier:check` — PASS.
- [ ] **Step 5: Commit** `feat(supplier): add onboarding, lifecycle and site endpoints`.

### Task 6: Transactional outbox to Kafka

**Files:**
- Modify: `gradle/libs.versions.toml` (Modulith BOM), `services/supplier/build.gradle.kts`
  (`spring-modulith-starter-core`, `-starter-jdbc`, `-events-api`, `-events-kafka`,
  `-starter-namastack`, `spring-kafka`, `project(":libs:contracts")`; test:
  `spring-modulith-starter-test`, `testcontainers-kafka`)
- Create: `services/supplier/src/main/resources/db/migration/V2__event_outbox.sql`
  (Modulith `event_publication` + Namastack `outbox_record`, `outbox_instance`,
  `outbox_partition`, DDL copied from the resolved jars)
- Create (package `com.ethicalsource.supplier.events`): `EventsConfig.java`
  (`EventExternalizationConfiguration`, `NewTopic supplierEvents`), `EnvelopeMapper.java`,
  `package-info.java` (`@ApplicationModule` shared module)
- Modify: the five Task 4 event records — annotate `@Externalized("supplier.events.v1::#{supplierId()}")`
- Modify: `application.yml` (`spring.modulith.events.externalization.mode=outbox`, schema init
  off, `spring.kafka.producer` idempotence on and `acks=all`)
- Test: `.../ModularityTest.java`, `.../events/EnvelopeMapperTest.java`,
  `.../events/SupplierEventsKafkaIT.java`, `.../events/OutboxResilienceIT.java`,
  `.../events/EventContractTest.java`

**Interfaces:**
- Consumes: `EventEnvelope`, `ContractSchemas`, `EventTypes` (Task 3); events from Task 4.
- Produces:
  - `EnvelopeMapper.toEnvelope(Object event): EventEnvelope<Object>` — `type` from a
    `Map<Class<?>, String>` to `EventTypes`, version 1, `eventId` and `occurredAt` from the
    event itself; the payload omits those two fields,
    `traceparent` from the current span (null if none), producer `supplier-service`,
    `subject` = supplier id. Unknown event class → `IllegalStateException` (fail loudly).
  - The externalization config maps every `@Externalized` event through `EnvelopeMapper` and
    sets Kafka header `esp-event-type`.
  - `ModularityTest`: `ApplicationModules.of(SupplierApplication.class).verify()`.
    Modules: `supplier`, `certificate` (Task 7), `trust` (Task 8), `eligibility` (Task 9),
    `me`, `events`.

- [ ] **Step 1: Write the failing tests**
  - `EnvelopeMapperTest`: `new SupplierApproved(id, t, "SUP-001")` → type
    `supplier.SupplierApproved`, subject `SUP-001`, version 1, `eventId` = `id`; mapping the
    same event twice gives the same `eventId`; an unmapped class throws.
  - `EventContractTest`: for each event class, build a sample instance, map it, serialise with
    the app's `JsonMapper`, `ContractSchemas.validate` → no errors. Fails if an event class has
    no mapping (scan `@Externalized` types in the base package).
  - `SupplierEventsKafkaIT` (Postgres + `apache/kafka:4.4.0` containers): officer creates and
    approves a supplier via MockMvc; a test consumer on `supplier.events.v1` receives
    SupplierRegistered then SupplierApproved, in that order, both with key `SUP-001`, each
    valid per `ContractSchemas`.
  - `OutboxResilienceIT`: pause the Kafka container, create + approve a supplier → both 2xx;
    assert `outbox_record` has 2 incomplete rows; unpause; within 30 s both events arrive in
    order and the rows are completed. Use Awaitility.
  - `ModularityTest` passes with the current modules.
- [ ] **Step 2: Run** `./gradlew :services:supplier:test` — new tests FAIL.
- [ ] **Step 3: Implement** dependencies, migration, config, mapper, annotations. Verify via
  context7 how Namastack is told the Kafka key with Modulith's `outbox` mode (the `::` key
  expression must become Namastack's `record_key`, or ordering is not per supplier: assert
  in the IT by reading `outbox_record.record_key`).
- [ ] **Step 4: Run** `./gradlew :services:supplier:check` — PASS.
- [ ] **Step 5: Commit** `feat(supplier): publish domain events to Kafka via transactional outbox`.

### Task 7: Certificates

**Files:**
- Create: `db/migration/V3__certificates.sql`
- Create (package `com.ethicalsource.supplier.certificate`): `Certificate.java`,
  `CertificateStatus.java`, `CertificateStandard.java`, `CertificateRepository.java`,
  `CertificateService.java`, `CertificateExpiryJob.java`, `events/CertificateVerified.java`,
  `events/CertificateExpired.java`, `web/CertificateController.java` + DTOs
- Modify: `SupplierApplication.java` (`@EnableScheduling`)
- Test: `CertificateTest.java`, `CertificateApiIT.java`, `CertificateExpiryJobIT.java`

**Interfaces:**
- Consumes: Task 2 access helpers; `SupplierRepository` (supplier must exist and not be
  REJECTED); outbox from Task 6.
- Produces:
  - Table `certificate(id uuid pk, supplier_id fk, standard, certificate_number, issuer,
    materials text[], valid_from date, valid_to date, status, rejection_reason, submitted_by,
    verified_by, created_at, version)`, unique `(standard, certificate_number)`.
  - `enum CertificateStandard { FAIR_TRADE, GOTS, OEKO_TEX, SA8000, BCI, RCS }`.
  - `enum CertificateStatus { PENDING_VERIFICATION, VERIFIED, REJECTED, EXPIRED }`.
  - `Certificate.isValidOn(LocalDate day): boolean` — VERIFIED and
    `validFrom <= day <= validTo` (inclusive both ends).
  - Endpoints under `/api/suppliers/{id}/certificates`:
    `POST` [owning SUPPLIER, OFFICER] `{standard, certificateNumber, issuer, materials[],
    validFrom, validTo}` → 201 (validTo > validFrom, materials 1–20 codes);
    `GET` [OFFICER, AUDITOR, owner] list; `POST /{certId}/verify` [OFFICER];
    `POST /{certId}/reject` [OFFICER] `{reason}`.
  - Verify emits `CertificateVerified`; verifying a certificate whose `validTo` is before today
    → 409 `certificate-expired`; duplicate standard+number → 409 `duplicate`.
  - `CertificateExpiryJob.expireDue(LocalDate today): int` — marks VERIFIED certificates with
    `validTo < today` EXPIRED, emits one `CertificateExpired` per certificate, returns the
    count; scheduled daily at 00:05 UTC (`esp.certificates.expiry-cron`) and callable directly
    in tests. Uses an injected `Clock`.

- [ ] **Step 1: Write the failing tests**
  - `CertificateTest`: `isValidOn` true on `validFrom` and on `validTo`, false the day after;
    verify twice → conflict.
  - `CertificateApiIT`: supplier submits for own id → 201, lower-case `cotton` stored as
    `COTTON`; supplier submits for `SUP-002` → 403; officer verifies → 200 and a
    `CertificateVerified` reaches Kafka; verify again → 409; same number again → 409
    `duplicate`; validTo before validFrom → 400.
  - `CertificateExpiryJobIT`: two VERIFIED certificates, one with `validTo` yesterday →
    `expireDue(today)` returns 1, only that one is EXPIRED, one `CertificateExpired` event.
- [ ] **Step 2: Run** `./gradlew :services:supplier:test` — FAIL.
- [ ] **Step 3: Implement.**
- [ ] **Step 4: Run** `./gradlew :services:supplier:check` — PASS (incl. `ModularityTest`).
- [ ] **Step 5: Commit** `feat(supplier): add certificate submission, verification and expiry`.

### Task 8: Trust score policy, history and auto-ban

**Files:**
- Create: `db/migration/V4__trust_history.sql`
- Create (package `com.ethicalsource.supplier.trust`): `TrustCause.java`, `TrustPolicy.java`,
  `TrustAdjustment.java`, `TrustScoreService.java`, `TrustEventsListener.java`,
  `web/TrustHistoryController.java`; event `supplier/events/TrustScoreChanged.java`
- Modify: `Supplier.java` (add `adjustTrust`)
- Test: `TrustPolicyTest.java`, `SupplierTrustTest.java`, `TrustScoreConcurrencyIT.java`,
  `TrustHistoryApiIT.java`

**Interfaces:**
- Consumes: `CertificateExpired` (Task 7) as an in-process event.
- Produces:
  - Table `trust_score_change(id uuid pk, supplier_id fk, previous_score, new_score, delta,
    cause, reason, source_event_id uuid unique, created_at)`; `source_event_id` makes a
    replayed event a no-op.
  - `enum TrustCause { CERTIFICATE_EXPIRED, AUDIT_CLOSED, RULE_VIOLATED }` (last two used in
    phase 3).
  - `TrustPolicy.deltaFor(TrustCause cause): int` — CERTIFICATE_EXPIRED → −10 (others throw
    `UnsupportedOperationException` until phase 3). `TrustPolicy.BAN_THRESHOLD = 40`.
  - `Supplier.adjustTrust(int delta, String reason, TrustCause cause): TrustAdjustment` — clamps
    to 0..100, registers `TrustScoreChanged`; if the new score < 40 and status is APPROVED,
    also bans with `automatic=true` and registers `SupplierBanned`. No-op (no event) if the
    clamped score is unchanged.
  - `TrustEventsListener.on(CertificateExpired)` — `@ApplicationModuleListener` (own
    transaction, after commit, recorded in the publication registry); calls
    `TrustScoreService.apply(supplierId, cause, reason, sourceEventId)`, which is
    `@Retryable` on `OptimisticLockingFailureException` (Framework 7 resilience, max 5
    attempts, jittered backoff; `@EnableResilientMethods` on the app).
  - `GET /api/suppliers/{id}/trust-score/history` [OFFICER, AUDITOR, owner] → newest first.

- [ ] **Step 1: Write the failing tests**
  - `TrustPolicyTest`: certificate expiry → −10.
  - `SupplierTrustTest`: 70 −10 → 60, one TrustScoreChanged; 45 −10 → 35, banned automatically
    (TrustScoreChanged then SupplierBanned, in that order); score 5 −10 → 0 (clamped); a PENDING
    supplier dropping below 40 is not banned.
  - `TrustScoreConcurrencyIT`: approved supplier at 70 with two VERIFIED certificates that
    both expired yesterday; run `expireDue(today)` → eventually score 50, history has exactly
    two rows, version advanced by two. Then replay one `CertificateExpired` with the same
    event id → still two rows.
  - `TrustHistoryApiIT`: owner reads own history → 200; another supplier → 403.
- [ ] **Step 2: Run** `./gradlew :services:supplier:test` — FAIL.
- [ ] **Step 3: Implement.** The history row's `source_event_id` is
  `CertificateExpired.eventId()`.
- [ ] **Step 4: Run** `./gradlew :services:supplier:check` — PASS.
- [ ] **Step 5: Commit** `feat(supplier): move trust score only through domain events, auto-ban below 40`.

### Task 9: Eligibility endpoint for provenance

**Files:**
- Create (package `com.ethicalsource.supplier.eligibility`): `EligibilityService.java`,
  `Eligibility.java`, `web/EligibilityController.java`
- Test: `EligibilityServiceTest.java`, `EligibilityApiIT.java`

**Interfaces:**
- Consumes: `SupplierRepository`, `CertificateRepository`, `Clock`.
- Produces (provenance calls this in 2b; keep the shape stable):
  - `GET /api/suppliers/{id}/eligibility?material=COTTON` [SERVICE, OFFICER] →
    `Eligibility {supplierId, material, eligible: boolean, status, reasons: string[],
    certificates: [{id, standard, validTo}], checkedAt}`.
  - Reasons (stable codes): `SUPPLIER_NOT_APPROVED`, `SUPPLIER_BANNED`,
    `NO_VALID_CERTIFICATE_FOR_MATERIAL`. `eligible` = no reasons.
  - Unknown supplier → 404 (provenance treats it as a rejection, not an outage).
  - Material missing or not matching the material pattern → 400.

- [ ] **Step 1: Write the failing tests**
  - `EligibilityServiceTest` (fixed `Clock`): approved + VERIFIED COTTON cert valid through
    today → eligible; same cert with `validTo` yesterday → `NO_VALID_CERTIFICATE_FOR_MATERIAL`;
    BANNED → `SUPPLIER_BANNED` (and the cert reason too if applicable); PENDING →
    `SUPPLIER_NOT_APPROVED`; material `cotton` → treated as `COTTON`.
  - `EligibilityApiIT`: SERVICE-role token → 200; supplier token → 403; `SUP-999` → 404;
    `material=` → 400.
- [ ] **Step 2: Run** — FAIL. **Step 3: Implement.** **Step 4: Run**
  `./gradlew :services:supplier:check` — PASS.
- [ ] **Step 5: Commit** `feat(supplier): add eligibility check for ledger writes`.

### Task 10: Run it on Compose and kind, seed and smoke

**Files:**
- Modify: `deploy/compose/compose.services.yaml` (supplier `depends_on` kafka healthy; pass
  `SUPPLIER_DB_PASSWORD` instead of `SPRING_DATASOURCE_PASSWORD` — the one-env-var gap)
- Modify: `deploy/helm/esp/values.yaml` (supplier `waitFor: ["postgres:5432", "kafka:9092"]`)
- Modify: `deploy/config/supplier.env` (`ESP_KAFKA_REPLICATION_FACTOR=1`, expiry cron)
- Create: `scripts/seed-demo.sh` — idempotent; via the gateway with the officer token:
  creates `Green Valley Cotton Co-op` (IN) if no supplier of that name exists, asserts its id
  is `SUP-001` (the realm user's claim; fail with a clear message otherwise), approves it,
  adds a FARM site, then with the supplier token submits a FAIR_TRADE COTTON certificate valid
  for one year, and the officer verifies it.
- Modify: `scripts/smoke.sh` — after the existing 4 checks: run the seed; check
  `GET /api/suppliers/SUP-001` (officer) → APPROVED with ≥ 1 site; supplier token on
  `/api/suppliers/SUP-002` → 403 problem+json; eligibility with the officer token for COTTON →
  `"eligible":true`. Then check that a `supplier.SupplierApproved` message is on the topic,
  via `kafka-console-consumer.sh --from-beginning --max-messages`/`--timeout-ms` run
  by `docker compose exec kafka` (Compose) or `kubectl exec` into the Strimzi broker pod (kind);
  `smoke.sh` gets a third argument `compose|kind` to pick the method.
- Modify: `Makefile` (`seed` target; `smoke` passes the mode), `.github/workflows/*.yml` if the
  smoke call changes.

- [ ] **Step 1: Compose** — with a scratch env file (agents can't read `.env`):
  `docker compose --env-file <scratch> up -d --build --wait`, then
  `GATEWAY_HOST_PORT=18080 make smoke`. Expected: every check `OK`, `smoke passed`.
- [ ] **Step 2: Kafka outage on Compose** — `docker compose stop kafka`; reject a new supplier
  via curl → 200; `docker compose start kafka`; within 60 s the `SupplierRejected` message is
  on the topic. Record the result in the PR description.
- [ ] **Step 3: kind** — `make kind-deploy` (existing cluster `esp`, or `make kind-up` first),
  then the kind smoke. Expected: `smoke passed`, supplier pod 0 restarts.
- [ ] **Step 4: `make chart-check` and `tilt ci`** — both pass.
- [ ] **Step 5: Commit** `feat(deploy): wire supplier to Kafka and seed demo supplier data` and
  `test(smoke): cover onboarding, ownership, eligibility and events`.

### Task 11: ADRs and docs

**Files:**
- Create: `docs/adr/0011-spring-data-jdbc.md` (vs JPA and plain JdbcClient: aggregates, no
  lazy loading, CTEs in 2b),
  `docs/adr/0012-transactional-outbox-modulith-namastack.md` (vs Modulith module-listener
  externalization — no per-key ordering, the reference docs say so; vs Debezium CDC — one more
  moving part; vs hand-rolled — reinventing retries/partitioning; consequences: two outbox
  tables, at-least-once so consumers dedupe by `eventId` from phase 3),
  `docs/adr/0013-event-contracts-json-schema.md` (envelope, topic per aggregate stream keyed
  by aggregate id, versioning rule: additive change = same version, breaking = `.v2` topic and
  schema; why not Avro + registry now),
  `docs/adr/0014-trust-score-event-driven.md` (only events move it, optimistic locking + retry,
  idempotency by source event, auto-ban threshold 40, manual ban/reinstate stays with officers)
- Modify: `docs/adr/README.md` (index), `docs/architecture/overview.md` (supplier modules,
  event flow diagram), `README.md` (what phase 2a adds, `make seed`, API docs URL)

- [ ] **Step 1: Write** the ADRs in the `0000-template.md` format and update the docs.
- [ ] **Step 2: Check** every ADR is linked from `docs/adr/README.md` and every new make
  target in the README exists in the `Makefile`.
- [ ] **Step 3: Commit** `docs: record persistence, outbox, contracts and trust-score decisions`.

---

## After the plan

- Update the `phase-1-deferred` memory: the four phase-2 items are closed by Tasks 1, 2 and 10.
- Plan 2b (provenance) is written after this PR merges, against the eligibility contract in
  Task 9 and the contracts module from Task 3. 2b also adds the Keycloak service-account
  client for provenance (`SERVICE` role) and the first idempotent consumer if it needs one.
