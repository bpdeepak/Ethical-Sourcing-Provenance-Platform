# Phase 3a — Compliance Service Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** a new `compliance-service` where officers configure typed rules, rules judge supplier and
provenance events and raise alerts, auditors run audits whose outcome moves the supplier's trust
score, and the audit-failure chain (audit FAILED → trust drop → ban → alerts) runs end to end
through Kafka, with the platform's first idempotent consumers, retry topics and dead-letter topics.

**Architecture:** A consumer convention in `libs/platform-starter` (envelope parsing and schema
validation, per-group retry topics and DLT through Spring Kafka non-blocking retries, a dead-letter
counter) is used first by supplier (consumes `compliance.events.v1`, moves trust) and then by
compliance (consumes `supplier.events.v1` and `provenance.events.v1`). Compliance is a Spring Data
JDBC + Modulith service like provenance: read models built from events, a rule catalogue of small
typed classes, alerts deduplicated by a partial unique index, an audit aggregate with findings, an
auditor directory read from the Keycloak Admin API, and its own events published through the
Modulith + Namastack outbox to `compliance.events.v1`.

**Tech Stack:** Java 25, Spring Boot 4.2.0, Spring Data JDBC + `JdbcClient`, Flyway, Spring Modulith
2.2.0 (+ Namastack outbox), Spring Kafka 4 (`@RetryableTopic` / `RetryTopicConfiguration`), Spring
Security OAuth2 client (client credentials, as provenance), `@HttpExchange` + `RestClient`,
Micrometer, Testcontainers 2 (Postgres 18, Kafka 4.4, Keycloak 26.8 as a `GenericContainer`),
WireMock 3.

**Spec:** `docs/superpowers/specs/2026-12-14-phase-3a-compliance-design.md` (owner picked rule
option A, 2026-12-14; §8 holds the builder-check answers), parent
`docs/superpowers/specs/2026-12-12-provenance-platform-rebuild-design.md` §6.1–6.3, §10a.

## Global Constraints

- Branch `feat/phase-3a-compliance` (cut from `main` 909bee3, spec committed in 172b774). The owner
  opens and merges the PR. Individual conventional commits, no squash, subject ≤ 72 chars, no AI
  attribution anywhere.
- Spring Data JDBC only (ADR 0011); `JdbcClient` for read-model upserts, dedupe inserts and list
  queries. Jackson 3 (`tools.jackson.*`). Flyway owns every table (Modulith/Namastack schema init
  off, outbox DDL copied from supplier `V2__event_outbox.sql`).
- New versions only in `gradle/libs.versions.toml`; check Maven Central for the latest patch. Use
  context7 before writing against: Spring Kafka 4 non-blocking retries (`RetryTopicConfigurationBuilder`,
  `retryTopicSuffix`/`dltSuffix`, `notRetryOn`, `autoCreateTopicsWith`, `DltHandler`), Spring Kafka
  `JsonDeserializer` replacements on Jackson 3, Keycloak Admin REST `GET /roles/{role}/users`, Keycloak
  realm import of service-account client roles.
- Package roots `com.ethicalsource.platform.events` (starter) and `com.ethicalsource.compliance`.
  Compliance Modulith modules: `views`, `rules`, `alerts`, `audits`, `directory`, `events`, plus
  `web` (advice). No cycles (`ModularityTest`).
- Topics: `compliance.events.v1`, 3 partitions, replication `ESP_KAFKA_REPLICATION_FACTOR` (default
  1), key = supplier id, `retention.ms=-1` (also added to `supplier.events.v1` and
  `provenance.events.v1`). Header `esp-event-type` as supplier/provenance.
- Consumer groups: `supplier-service`, `compliance-service`. Retry topics
  `<topic>.<group>-retry-<n>`, DLT `<topic>.<group>-dlt`. 4 attempts in total, back-off 1 s initial,
  multiplier 4 (1 s, 4 s, 16 s), all env-overridable (`ESP_EVENTS_ATTEMPTS`,
  `ESP_EVENTS_BACKOFF_INITIAL`, `ESP_EVENTS_BACKOFF_MULTIPLIER`). Counter `esp.events.dead_lettered`
  tags `topic`, `group`, `type`. `auto-offset-reset: earliest`.
- Enums (stable codes): rule severity `LOW, MEDIUM, HIGH, CRITICAL`; rule types `YIELD_EXCEEDED,
  TRUST_SCORE_BELOW, SUPPLIER_BANNED, CERTIFICATE_EXPIRING`; alert status `OPEN, ACKNOWLEDGED,
  RESOLVED, DISMISSED`; audit status `SCHEDULED, IN_PROGRESS, CLOSED, CANCELLED`; outcome `PASSED,
  FAILED`; finding category `LABOUR, HEALTH_SAFETY, ENVIRONMENT, TRACEABILITY, OTHER`; finding
  severity `MINOR, MAJOR, CRITICAL`. Audit `standard` pattern `^[A-Z][A-Z_]{1,31}$`.
- Trust deltas (supplier `TrustPolicy`): certificate expired −10; audit PASSED +5; audit FAILED
  −20 −10×critical −5×major, floor −50; rule violated with `affectsTrust` LOW −2, MEDIUM −5,
  HIGH −10, CRITICAL −20; `affectsTrust=false` → no delta, no history row. Ban threshold 40.
- Problem types (RFC 9457 via `PlatformException`, base `https://errors.ethicalsource.dev/`):
  400 `validation-failed`; 403 `forbidden`; 404 `not-found`; 409 `invalid-transition`,
  `concurrent-modification`; 422 `outcome-not-allowed`, `unknown-supplier`, `not-an-auditor`;
  503 `directory-unavailable` with `Retry-After: 5`.
- Limits: 50 findings per audit; alert/audit lists paged, default 20, max 100; auditor cache 5 min.
- **One Spring context for every compliance IT**: all extend `ComplianceIT` (Task 4) and add no
  `@SpringBootTest` properties, `@MockitoBean`s or profiles of their own. Target
  `:services:compliance:test` < 4 min. Supplier ITs added here reuse supplier's existing base.
- Comments one line, explain why. ADRs in Task 14.

## Review Focus

1. **The same event delivered twice** (consumer crashes after commit, before the offset commit) —
   no second read-model change, violation, alert or trust change. Pinned in Task 3
   (`ComplianceEventsKafkaIT.redeliveryChangesNothing`) and Task 7 (`RuleEvaluationIT.redelivery`).
2. **A malformed or schema-invalid message** — goes to the group's DLT on the first attempt, the
   counter moves, and the next message on the same partition is still processed. Pinned in Task 2
   (`RetryTopicsIT.poisonSkipsRetries`) and Task 5 (`SupplierViewsIT.poisonDoesNotBlock`).
3. **Two replicas raise the same alert at once** — one alert, both violations linked to it, no 500.
   Pinned in Task 7 (`AlertDedupeIT.concurrentRaise`).
4. **An auditor opens or closes another auditor's audit; a supplier reads its own open audit** —
   404 for the first, findings absent for the second. Pinned in Task 11 (`AuditVisibilityIT`).
5. **A trust drop triggering more trust drops** — `TRUST_SCORE_BELOW` violation published with
   `affectsTrust=false`; supplier records nothing. Pinned in Task 3
   (`ComplianceEventsKafkaIT.nonTrustViolationIgnored`) and Task 7
   (`RuleEvaluationIT.trustRulesNeverAffectTrust`).

---

### Task 1: Compliance event contracts

**Files:**
- Create: `libs/contracts/src/main/resources/schemas/compliance.{AuditScheduled,AuditClosed,RuleViolated,AlertRaised}.v1.json`
- Create: `libs/contracts/src/test/resources/samples/{AuditScheduled,AuditClosed,RuleViolated,AlertRaised}.json`
- Modify: `libs/contracts/src/main/java/com/ethicalsource/contracts/EventTypes.java`, the existing
  sample-driven contract test (add the four samples to its parameter list)

**Interfaces:**
- Produces: `EventTypes.AUDIT_SCHEDULED = "compliance.AuditScheduled"`, `AUDIT_CLOSED`,
  `RULE_VIOLATED`, `ALERT_RAISED`. Payloads (all `additionalProperties: false`, ids uuid-formatted,
  `supplierId` pattern `^SUP-[0-9]{3,}$` as existing schemas):
  - AuditScheduled `{auditId, supplierId, siteId: uuid|null, standard, auditorId, dueDate: date}`
  - AuditClosed `{auditId, supplierId, standard, outcome: PASSED|FAILED, findings: {minor, major, critical: int ≥ 0}}`
  - RuleViolated `{violationId, ruleId, ruleType, supplierId, severity, affectsTrust: bool, sourceEventId: uuid|null, evidence: object}`
  - AlertRaised `{alertId, ruleId, ruleType, supplierId, severity, title, violationId}`

- [ ] **Step 1: Write the failing tests** — each sample validates; mutated samples fail
  (AuditClosed with `outcome: "MAYBE"`, negative `critical`; RuleViolated without `affectsTrust`).
- [ ] **Step 2: Run** `./gradlew :libs:contracts:test` — FAIL.
- [ ] **Step 3: Implement** the schemas and constants.
- [ ] **Step 4: Run** `./gradlew :libs:contracts:test` — PASS.
- [ ] **Step 5: Commit** `feat(contracts): add compliance event schemas`.

### Task 2: Consumer convention in the platform starter

**Files:**
- Create (package `com.ethicalsource.platform.events`): `IncomingEvent.java`,
  `EnvelopeParser.java`, `PoisonEventException.java`, `EventConsumerProperties.java`,
  `RetryTopicsFactory.java`, `DeadLetterRecorder.java`, `PlatformEventsAutoConfiguration.java`
- Modify: `libs/platform-starter/build.gradle.kts` (`compileOnly`/`testImplementation`
  `spring-kafka`, `:libs:contracts` as `compileOnly`, Testcontainers Kafka for tests),
  `META-INF/spring/...AutoConfiguration.imports`
- Test: `EnvelopeParserTest.java`, `RetryTopicsIT.java` (starter's own small Spring context)

**Interfaces:**
- Produces:
  - `record IncomingEvent(UUID eventId, String type, int version, Instant occurredAt, String subject, JsonNode payload)`
  - `EnvelopeParser.parse(String json): IncomingEvent` — parses, then `ContractSchemas.validate`;
    any parse or validation error, or an unknown type/version, → `PoisonEventException` (message
    lists the errors). `EnvelopeParser.knows(String type, int version): boolean`.
  - `RetryTopicsFactory.forTopic(KafkaTemplate<?,?> template, String topic, String group): RetryTopicConfiguration`
    — attempts/back-off from `EventConsumerProperties` (`esp.events.attempts=4`,
    `esp.events.backoff.initial=1s`, `esp.events.backoff.multiplier=4`), suffixes
    `.<group>-retry` / `.<group>-dlt`, `notRetryOn(PoisonEventException, NotFoundException)`,
    topics auto-created with 3 partitions and `ESP_KAFKA_REPLICATION_FACTOR`; DLT handler →
    `DeadLetterRecorder.record(ConsumerRecord<?,?>, Exception)` logs event id/type/exception and
    increments `esp.events.dead_lettered{topic,group,type}`.
  - Auto-configuration active only `@ConditionalOnClass(KafkaTemplate.class)`.

- [ ] **Step 1: Write the failing tests** — `EnvelopeParserTest`: a supplier sample parses to the
  right `IncomingEvent`; non-JSON, missing `eventId`, wrong payload field, unknown type → each
  `PoisonEventException`. `RetryTopicsIT`: a test listener on `test.events.v1` built with the
  factory (group `g1`): a poison record lands on `test.events.v1.g1-dlt` after exactly 1 delivery
  and the counter is 1 (`poisonSkipsRetries`); a handler that throws twice then succeeds is called
  3 times and nothing reaches the DLT; a second group `g2` on the same topic gets its own
  `.g2-retry-*` topics (two groups never share retry topics). Back-off shrunk via properties in the
  test (10 ms).
- [ ] **Step 2: Run** `./gradlew :libs:platform-starter:test` — FAIL.
- [ ] **Step 3: Implement.**
- [ ] **Step 4: Run** `./gradlew :libs:platform-starter:check :services:supplier:compileJava :services:provenance:compileJava` — PASS.
- [ ] **Step 5: Commit** `feat(platform): add the event consumer convention`.

### Task 3: Supplier moves trust from audit and rule events

**Files:**
- Create: `services/supplier/src/main/java/com/ethicalsource/supplier/supplier/TrustInput.java`
  (sealed, replaces `TrustCause` as the policy input; `TrustCause` stays as the stored cause),
  `.../trust/ComplianceEventsListener.java`
- Modify: `.../trust/TrustPolicy.java`, `.../trust/TrustScoreService.java`,
  `.../trust/TrustEventsListener.java`, `.../supplier/Supplier.java` (`adjustTrust` returns the
  adjustment even when unchanged, as today), `.../events/EventsConfig.java` (`retention.ms=-1`),
  `services/provenance/.../events/EventsConfig.java` (`retention.ms=-1`),
  `services/supplier/build.gradle.kts` (if the starter needs `spring-kafka` explicitly),
  `services/supplier/src/main/resources/application.yml` (consumer group, offset reset)
- Test: `TrustPolicyTest.java`, `TrustScoreServiceTest.java` (or the existing IT), `ComplianceEventsKafkaIT.java`

**Interfaces:**
- Consumes: Task 1 schemas, Task 2 `EnvelopeParser`, `RetryTopicsFactory`.
- Produces:
  - `sealed interface TrustInput permits CertificateExpiredInput, AuditClosedInput, RuleViolatedInput`;
    `record AuditClosedInput(String outcome, int minor, int major, int critical)`,
    `record RuleViolatedInput(String severity, boolean affectsTrust)`,
    `record CertificateExpiredInput()`; `TrustInput.cause(): TrustCause`.
  - `TrustPolicy.deltaFor(TrustInput): int` (values in Global Constraints).
  - `TrustScoreService.apply(String supplierId, TrustInput input, String reason, UUID sourceEventId): void`
    — a delta-0 outcome after clamping still appends a history row with `previous == new` so the
    source event counts as seen; an `affectsTrust=false` input returns before touching anything.
  - Listener group `supplier-service` on `compliance.events.v1`: AuditClosed and RuleViolated →
    `apply` with the envelope `eventId`; other types skipped; unknown supplier → `NotFoundException`
    → DLT without retries.

- [ ] **Step 1: Write the failing tests** — `TrustPolicyTest`: PASSED +5; FAILED 0/0/0 −20;
  FAILED major 1 critical 1 −35; FAILED critical 5 → −50 (floor); MEDIUM rule −5; CRITICAL −20.
  Service test: supplier at 0 gets a FAILED audit → history row with delta 0, a replay of the same
  event id is skipped. `ComplianceEventsKafkaIT` (extends supplier's IT base): publish an AuditClosed
  FAILED (1 critical, 1 major) for an approved supplier at 70 → within 30 s score 35, status BANNED,
  `TrustScoreChanged` and `SupplierBanned` on `supplier.events.v1`; publish it again
  (`redeliveryChangesNothing`) → still 35, one history row; RuleViolated `affectsTrust=false` HIGH
  (`nonTrustViolationIgnored`) → no history row; AuditClosed for `SUP-999` → on
  `compliance.events.v1.supplier-service-dlt`.
- [ ] **Step 2: Run** `./gradlew :services:supplier:test --tests '*TrustPolicy*' --tests '*TrustScore*' --tests '*ComplianceEventsKafkaIT'` — FAIL.
- [ ] **Step 3: Implement.** Keep `CertificateExpired` behaviour identical (−10).
- [ ] **Step 4: Run** `./gradlew :services:supplier:check :services:provenance:compileJava` — PASS.
- [ ] **Step 5: Commit** `feat(supplier): adjust trust from audit and rule events`.

### Task 4: Compliance service skeleton, schema and shared IT base

**Files:**
- Create: `services/compliance/build.gradle.kts` (as provenance, minus circuit breaker and AOP; plus
  `:libs:platform-starter` events usage), `ComplianceApplication.java`, `ClockConfig.java`,
  `web/ComplianceExceptionAdvice.java` (optimistic lock → 409 `concurrent-modification`),
  `src/main/resources/application.yml` (as provenance: outbox, Namastack, `esp.security.public-paths:
  /api/compliance/v3/api-docs/**`, springdoc path `/api/compliance/v3/api-docs`, Kafka consumer group
  `compliance-service`, `auto-offset-reset: earliest`, OAuth2 client registration
  `esp-compliance` with `${COMPLIANCE_CLIENT_SECRET:}`, `esp.keycloak.admin-url`
  `${KEYCLOAK_ADMIN_URL:http://keycloak:8080}`, `esp.keycloak.realm: esp`)
- Create: `db/migration/V1__compliance.sql` (every table in spec §5.1 with the constraints below),
  `V2__event_outbox.sql` (copy), `V3__seed_rules_and_yields.sql`
- Modify: `settings.gradle.kts` (add `services:compliance`)
- Test: `ComplianceIT.java` (base), `ComplianceSchemaIT.java`, `ModularityTest.java`, `OpenApiSnapshotIT.java`

**Interfaces:**
- Produces: tables `rule`, `rule_violation`, `alert` (partial unique index
  `alert_live_key ON alert(rule_id, dedupe_key) WHERE status IN ('OPEN','ACKNOWLEDGED')`), `audit`,
  `finding` (FK `audit_id`, `ON DELETE CASCADE`), `supplier_view`, `certificate_view`,
  `yield_reference` (PK on the four material/unit columns, `0 < min_yield <= max_yield`),
  `processed_event (consumer text, event_id uuid, processed_at timestamptz, PRIMARY KEY(consumer, event_id))`;
  CHECK constraints for every enum in Global Constraints. Seed: one enabled rule per type —
  `YIELD_EXCEEDED` MEDIUM `{tolerancePercent: 5}`, `TRUST_SCORE_BELOW` HIGH `{threshold: 50}`,
  `SUPPLIER_BANNED` CRITICAL `{}`, `CERTIFICATE_EXPIRING` LOW `{withinDays: 30}`; yields for the demo
  chain: COTTON→YARN kg/kg 0.85–0.95, YARN→FABRIC kg/m 1.2–1.6, FABRIC→GARMENT m/pcs 0.55–0.83, and
  same-material leftovers (X→X 0–1.0) for each of those materials.
- `abstract class ComplianceIT` — singleton Postgres 18, Kafka 4.4, Keycloak 26.8 (`GenericContainer`
  `quay.io/keycloak/keycloak:26.8.2`, `start-dev --import-realm` with `deploy/keycloak/realm-esp.json`
  mounted and its `${...}` secrets set as container env), WireMock; helpers `officer()`,
  `auditor(String sub)`, `supplier(String id)` as `ProvenanceIT`; `publish(String topic, String key, Object envelope)`
  and `await()` helpers; a `@BeforeEach` that truncates domain tables but not the seed rows (re-run V3's
  inserts or delete only non-seed rows; builder's call).

- [ ] **Step 1: Write the failing tests** — `ComplianceSchemaIT`: seed has 4 enabled rules and the
  demo yields; inserting a second OPEN alert for the same `(rule_id, dedupe_key)` fails, a second one
  after the first is RESOLVED succeeds; bad enum values fail. `ModularityTest` verifies modules.
  `OpenApiSnapshotIT` writes `frontend/openapi/compliance.json` (follow provenance's snapshot test).
- [ ] **Step 2: Run** `./gradlew :services:compliance:test` — FAIL.
- [ ] **Step 3: Implement.**
- [ ] **Step 4: Run** `./gradlew :services:compliance:check` — PASS.
- [ ] **Step 5: Commit** `feat(compliance): add the service skeleton and schema`.

### Task 5: Read models from supplier events

**Files:**
- Create (package `...compliance.views`): `SupplierView.java`, `CertificateView.java`,
  `ViewQueries.java` (JdbcClient), `SupplierEventsListener.java`, `ProcessedEvents.java`
  (package `...compliance.events`, shared by every listener), `package-info.java`
- Test: `SupplierViewsIT.java`, `ProcessedEventsIT.java`

**Interfaces:**
- Consumes: Task 2 parser + factory, Task 4 tables.
- Produces:
  - `ProcessedEvents.markIfNew(String consumer, UUID eventId): boolean` — `INSERT … ON CONFLICT DO
    NOTHING`, true when inserted; must run inside the caller's transaction.
  - `ViewQueries.supplier(String id): Optional<SupplierView>`, `certificatesExpiringBefore(LocalDate): List<CertificateView>`.
  - `record SupplierView(String supplierId, String name, String status, int trustScore, Instant lastEventAt)`;
    `record CertificateView(UUID certificateId, String supplierId, String standard, List<String> materials, LocalDate validTo, String status)`.
  - Listener group `compliance-service` on `supplier.events.v1`: Registered (insert PENDING, score 70),
    Approved/Rejected/Banned/Reinstated (status), TrustScoreChanged (score), CertificateVerified
    (VALID row), CertificateExpired (EXPIRED). Each handler: one transaction, `markIfNew`, then
    update only `WHERE last_event_at < :occurredAt` for the supplier row. Spring event
    `SupplierEventReceived(IncomingEvent)` published after the view update in the same transaction,
    for the rules module (Task 7) — views must not depend on rules.

- [ ] **Step 1: Write the failing tests** — `SupplierViewsIT`: registered + approved + trust 70→60
  → view APPROVED 60; a TrustScoreChanged with an older `occurredAt` arriving last leaves 60
  (`outOfOrderKeepsNewer`); the same event twice → one processed row, same view; a malformed record
  followed by a valid one (same key) → the malformed one on `supplier.events.v1.compliance-service-dlt`,
  the valid one applied (`poisonDoesNotBlock`); CertificateVerified then Expired → EXPIRED.
- [ ] **Step 2: Run** `./gradlew :services:compliance:test --tests '*Views*' --tests '*ProcessedEvents*'` — FAIL.
- [ ] **Step 3: Implement.**
- [ ] **Step 4: Run** the same command — PASS.
- [ ] **Step 5: Commit** `feat(compliance): build supplier and certificate views from events`.

### Task 6: Rule catalogue and the rules API

**Files:**
- Create (package `...compliance.rules`): `RuleType.java` (interface), `RuleTypeCode.java`,
  `Severity.java`, `Rule.java` (aggregate, `@Version`), `RuleRepository.java`, `RuleService.java`,
  `types/{YieldExceeded,TrustScoreBelow,SupplierBanned,CertificateExpiring}.java` (each with its
  params record), `MassBalance.java`, `UnitDimensions.java`, `YieldReferences.java`,
  `web/{RuleController,RuleTypeController,YieldController}.java` + request/response records
- Test: `MassBalanceTest.java`, `RuleTypesTest.java`, `RulesApiIT.java`

**Interfaces:**
- Produces:
  - `interface RuleType<P extends Record>` — `RuleTypeCode code()`, `Class<P> paramsType()`,
    `Map<String,Object> paramsSchema()` (JSON Schema as a map), `boolean affectsTrust()`,
    `Optional<Finding> evaluate(P params, RuleContext ctx)`; `record Finding(String supplierId,
    String dedupeKey, String title, Map<String,Object> evidence)`; `sealed interface RuleContext`
    with `LedgerTransform(IncomingEvent event)`, `TrustChanged(String supplierId, int previous, int now)`,
    `Banned(String supplierId, String reason)`, `CertificateScan(CertificateView cert, LocalDate today)`.
  - Params: `YieldParams(@DecimalMin("0") @DecimalMax("100") BigDecimal tolerancePercent)`,
    `ThresholdParams(@Min(0) @Max(100) int threshold)`, `NoParams()`,
    `WindowParams(@Min(1) @Max(365) int withinDays)`.
  - `MassBalance.check(List<Line> inputs, List<Line> outputs, YieldReferences refs, BigDecimal tolerancePercent): Result`
    with `sealed Result permits NotApplicable(String why), Within, Exceeded(BigDecimal inputTotal,
    BigDecimal outputTotal, BigDecimal maxYield)`; `record Line(String material, BigDecimal quantity, String unit)`.
    Normalise `g`/`t` to kg; `m`, `m2`, `l`, `pcs` stand alone; mixed dimensions on either side →
    NotApplicable; any material pair without a reference row → NotApplicable; max yield = largest
    `max_yield` of the present pairs.
  - API (rules: officer only; `/rule-types` and `/yields`: officer and auditor): `GET /api/compliance/rules`,
    `GET /rules/{id}`, `POST /rules {type, name, severity, params}`, `PUT /rules/{id} {name, severity,
    params, enabled, version}` (stale version → 409), `GET /rule-types` →
    `[{code, description, trigger, affectsTrust, paramsSchema}]`, `GET /yields`.
  - `RuleService.enabledFor(Class<? extends RuleContext>): List<ActiveRule>` with
    `record ActiveRule(Rule rule, RuleType<?> type, Record params)` for Task 7.

- [ ] **Step 1: Write the failing tests** — `MassBalanceTest`: 100 kg COTTON → 90 kg YARN within;
  → 99 kg YARN exceeded at 5 % (max 0.95 × 1.05 = 99.75 → 99 within, 100 exceeded: assert both);
  500 g + 0.1 t inputs normalise to 100.5 kg; kg in → m out with a FABRIC→GARMENT-style row
  works; mixed kg and pcs outputs → NotApplicable; unknown pair → NotApplicable; leftover of the
  input material counts as output. `RuleTypesTest`: TRUST_SCORE_BELOW 50 fires on 55→45, not on
  45→40 or 60→55; SUPPLIER_BANNED always; CERTIFICATE_EXPIRING 30 days fires on day 30, not 31;
  only YIELD_EXCEEDED `affectsTrust()`. `RulesApiIT`: officer creates a second TRUST_SCORE_BELOW at
  40; threshold 101 → 400 `validation-failed`; supplier POST → 403; PUT with stale version → 409;
  `/rule-types` lists 4 with schemas; auditor GET `/rules` → 403, GET `/rule-types` → 200.
- [ ] **Step 2: Run** `./gradlew :services:compliance:test --tests '*MassBalance*' --tests '*RuleTypes*' --tests '*RulesApiIT'` — FAIL.
- [ ] **Step 3: Implement.**
- [ ] **Step 4: Run** the same command — PASS.
- [ ] **Step 5: Commit** `feat(compliance): add the rule catalogue and rules API`.

### Task 7: Evaluating rules, recording violations, raising alerts

**Files:**
- Create (package `...compliance.rules`): `RuleEngine.java`, `Violation.java`,
  `ViolationRepository.java`, `events/RuleViolated.java`; (package `...compliance.alerts`):
  `Alert.java`, `AlertStatus.java`, `AlertRepository.java`, `AlertRaiser.java`,
  `events/AlertRaised.java`; (package `...compliance.events`): `EnvelopeMapper.java`,
  `EventsConfig.java` (topic bean, externalization as supplier), `ProvenanceEventsListener.java`
- Modify: rules module listens to `SupplierEventReceived` (Task 5)
- Test: `RuleEngineTest.java`, `RuleEvaluationIT.java`, `AlertDedupeIT.java`, `ComplianceEventsContractTest.java`

**Interfaces:**
- Consumes: Task 5 `SupplierEventReceived`, `ProcessedEvents`; Task 6 `RuleService.enabledFor`,
  `RuleType.evaluate`.
- Produces:
  - `RuleEngine.evaluate(RuleContext ctx, UUID sourceEventId): List<Violation>` — runs every enabled
    rule for the context, records violations (params snapshot, rule version), then keeps
    `affectsTrust=true` on only the most severe trust-affecting one (ties: first by rule id) and
    sets it false on the rest; publishes `RuleViolated` per violation.
  - `AlertRaiser.raiseOrLink(Violation v): Alert` — insert OPEN alert; on the partial-unique
    conflict (`DuplicateKeyException`), load the live alert and link the violation to it; publishes
    `AlertRaised` only when inserted. Insert inside a savepoint (or `ON CONFLICT DO NOTHING` +
    reselect) so the outer transaction survives the conflict.
  - Domain events `@Externalized("compliance.events.v1::#{supplierId()}")`:
    `RuleViolated(UUID eventId, Instant occurredAt, UUID violationId, UUID ruleId, String ruleType,
    String supplierId, String severity, boolean affectsTrust, @Nullable UUID sourceEventId,
    Map<String,Object> evidence)`, `AlertRaised(UUID eventId, Instant occurredAt, UUID alertId,
    UUID ruleId, String ruleType, String supplierId, String severity, String title, UUID violationId)`.
  - `ProvenanceEventsListener` group `compliance-service` on `provenance.events.v1`: TRANSFORM only
    (other ledger types: mark processed, nothing else); `markIfNew` + evaluation in one transaction.
    Rule titles: `"Output exceeds expected yield on <material> transform"`,
    `"<name> trust score fell below <threshold>"`, `"<name> was banned"`,
    `"<standard> certificate of <name> expires on <date>"` (name from `supplier_view`, id if absent).

- [ ] **Step 1: Write the failing tests** — `RuleEngineTest` (fakes): two YIELD_EXCEEDED rules
  LOW and HIGH on one event → two violations, only HIGH `affectsTrust`. `RuleEvaluationIT`:
  LedgerEventRecorded TRANSFORM 100 kg COTTON → 120 kg YARN → violation + OPEN alert +
  `RuleViolated`(`affectsTrust` true) and `AlertRaised` on `compliance.events.v1` keyed by supplier;
  same envelope again (`redelivery`) → still one violation, one alert; TrustScoreChanged 55→35 →
  TRUST_SCORE_BELOW alert and `RuleViolated` with `affectsTrust` false
  (`trustRulesNeverAffectTrust`); a second crossing while the alert is OPEN → second violation,
  same alert, no second `AlertRaised`; SupplierBanned → SUPPLIER_BANNED alert; a disabled rule never
  fires. `AlertDedupeIT.concurrentRaise`: 8 threads `raiseOrLink` on the same key → 1 alert, 8
  violations linked. `ComplianceEventsContractTest`: mapped envelopes validate against Task 1 schemas.
- [ ] **Step 2: Run** `./gradlew :services:compliance:test --tests '*RuleEngine*' --tests '*RuleEvaluationIT' --tests '*AlertDedupeIT' --tests '*ComplianceEventsContract*'` — FAIL.
- [ ] **Step 3: Implement.**
- [ ] **Step 4: Run** the same command — PASS.
- [ ] **Step 5: Commit** `feat(compliance): evaluate rules and raise alerts`.

### Task 8: Daily certificate expiry scan

**Files:**
- Create: `...compliance.rules.CertificateExpiryScan.java`
- Modify: `application.yml` (`esp.compliance.expiry-scan.cron: ${ESP_EXPIRY_SCAN_CRON:0 0 6 * * *}`)
- Test: `CertificateExpiryScanIT.java`

**Interfaces:**
- Consumes: `ViewQueries.certificatesExpiringBefore`, `RuleEngine.evaluate` with `CertificateScan`.
- Produces: `CertificateExpiryScan.run(): int` (number of violations), `@Scheduled` by the cron;
  source event id `null`; dedupe key = certificate id, so repeated runs and two replicas raise one
  live alert per certificate.

- [ ] **Step 1: Write the failing tests** — a VALID certificate expiring in 10 days, one in 60 days,
  one EXPIRED: `run()` → 1 violation, 1 alert; `run()` again → 2 violations, still 1 alert.
- [ ] **Step 2: Run** `./gradlew :services:compliance:test --tests '*CertificateExpiryScanIT'` — FAIL.
- [ ] **Step 3: Implement** (inject `Clock`).
- [ ] **Step 4: Run** the same command — PASS.
- [ ] **Step 5: Commit** `feat(compliance): scan for expiring certificates daily`.

### Task 9: Alerts API

**Files:**
- Create (package `...compliance.alerts`): `AlertService.java`, `AlertQueries.java`,
  `web/{AlertController,AlertResponse,AlertActionRequest}.java`
- Test: `AlertStateTest.java`, `AlertsApiIT.java`

**Interfaces:**
- Produces (officer only; others 403): `GET /api/compliance/alerts?status=&severity=&supplierId=&page=&size=`
  (newest first) → page of `AlertResponse {id, ruleId, ruleType, supplierId, supplierName, severity,
  title, status, note, raisedAt, updatedAt, updatedBy, version, violations: [{id, occurredAt,
  evidence}]}` (violations only in the detail); `GET /alerts/{id}`; `POST /alerts/{id}/acknowledge
  {version}`, `/resolve {version, note}`, `/dismiss {version, note}` (note required, 1–2000 chars).
  `Alert.acknowledge/resolve/dismiss(String userId, String note, Instant now)` throw
  `ConflictException("invalid-transition")` on illegal moves.

- [ ] **Step 1: Write the failing tests** — `AlertStateTest`: OPEN→ACK→RESOLVED ok; RESOLVED→ACK
  409; DISMISSED from OPEN ok. `AlertsApiIT`: filter by status and supplier; resolve without note
  → 400; stale version → 409 `concurrent-modification`; auditor and supplier → 403; resolved alert
  frees the key (a new violation raises a new alert).
- [ ] **Step 2: Run** `./gradlew :services:compliance:test --tests '*AlertState*' --tests '*AlertsApiIT'` — FAIL.
- [ ] **Step 3: Implement.**
- [ ] **Step 4: Run** the same command — PASS.
- [ ] **Step 5: Commit** `feat(compliance): add the alert workflow API`.

### Task 10: Auditor directory through the Keycloak Admin API

**Files:**
- Create (package `...compliance.directory`): `KeycloakAdminClient.java` (`@HttpExchange`),
  `DirectoryConfig.java` (RestClient with `OAuth2ClientHttpRequestInterceptor`, as provenance's
  supplier client; timeouts 1 s / 2 s), `AuditorDirectory.java`, `Auditor.java`,
  `DirectoryUnavailableException.java`, `web/AuditorController.java`
- Modify: `deploy/keycloak/realm-esp.json` — client `esp-compliance` (copy of `esp-provenance`,
  secret `${COMPLIANCE_CLIENT_SECRET}`), user `service-account-esp-compliance` with realm role
  `service` and `clientRoles: {"realm-management": ["view-users", "query-users"]}`
- Test: `AuditorDirectoryIT.java` (real Keycloak from `ComplianceIT`)

**Interfaces:**
- Produces: `AuditorDirectory.list(): List<Auditor>` (cached 5 min, Spring cache or a `Clock`-checked
  field), `AuditorDirectory.require(String userId): Auditor` (unknown or not an auditor → 422
  `not-an-auditor`); `record Auditor(String id, String username, String displayName)`; Keycloak
  unreachable or 5xx → `DirectoryUnavailableException` → 503 `directory-unavailable`, `Retry-After: 5`.
  `GET /api/compliance/auditors` (officer only). Client calls
  `GET {admin-url}/admin/realms/{realm}/roles/auditor/users?first=&max=100` until a short page.

- [ ] **Step 1: Write the failing tests** — `AuditorDirectoryIT`: list contains `auditor@demo.esp`
  with a non-blank id; `require(<officer's id>)` → 422; officer GET `/auditors` 200, supplier 403;
  with the admin URL pointed at WireMock returning 500 → 503 with `Retry-After` (switch the URL
  through a test-only property read per call, not a new context).
- [ ] **Step 2: Run** `./gradlew :services:compliance:test --tests '*AuditorDirectoryIT'` — FAIL.
- [ ] **Step 3: Implement.**
- [ ] **Step 4: Run** the same command — PASS.
- [ ] **Step 5: Commit** `feat(compliance): list auditors from Keycloak`.

### Task 11: Audits, findings and their events

**Files:**
- Create (package `...compliance.audits`): `Audit.java` (aggregate with `Set<Finding>`, `@Version`),
  `Finding.java`, `AuditStatus.java`, `Outcome.java`, `FindingCategory.java`, `FindingSeverity.java`,
  `AuditRepository.java`, `AuditService.java`, `AuditQueries.java`,
  `events/{AuditScheduled,AuditClosed}.java`, `web/{AuditController,...requests,AuditResponse}.java`
- Modify: `...compliance.events.EnvelopeMapper` (two more types)
- Test: `AuditTest.java`, `AuditsApiIT.java`, `AuditVisibilityIT.java`

**Interfaces:**
- Consumes: `ViewQueries.supplier` (exists and not REJECTED, else 422 `unknown-supplier`),
  `AuditorDirectory.require`.
- Produces: endpoints and rules exactly as spec §5.4; `Audit.schedule(...)`, `start(String auditorId)`,
  `addFinding(...)`, `removeFinding(UUID)`, `close(Outcome, String summary, Instant)`,
  `cancel(String reason, Instant)`; any CRITICAL finding + PASSED → `outcome-not-allowed`; 51st
  finding → 422 `validation-failed`; wrong state → 409 `invalid-transition`. Events
  `AuditScheduled(eventId, occurredAt, auditId, supplierId, siteId, standard, auditorId, dueDate)`,
  `AuditClosed(eventId, occurredAt, auditId, supplierId, standard, outcome, minor, major, critical)`,
  both `@Externalized("compliance.events.v1::#{supplierId()}")`.
  `AuditResponse {id, supplierId, supplierName, siteId, standard, scope, auditorId, dueDate, status,
  outcome, summary, findings (null for a supplier before CLOSED), version}`.

- [ ] **Step 1: Write the failing tests** — `AuditTest`: state machine incl. cancel from
  IN_PROGRESS and the CRITICAL rule. `AuditsApiIT`: officer schedules for an APPROVED supplier view
  with the real auditor id → 201, `AuditScheduled` on the topic; unknown supplier → 422; auditor
  starts, adds CRITICAL + MAJOR, closes PASSED → 422, closes FAILED → `AuditClosed` with
  `{minor:0, major:1, critical:1}`. `AuditVisibilityIT`: auditor with another `sub` → 404 on GET,
  start, findings and close; supplier SUP-002 sees its SCHEDULED audit with `findings` null and
  SUP-003 gets 404; officer list filtered by status.
- [ ] **Step 2: Run** `./gradlew :services:compliance:test --tests '*Audit*'` — FAIL.
- [ ] **Step 3: Implement.**
- [ ] **Step 4: Run** `./gradlew :services:compliance:check` — PASS; note the test task time (< 4 min).
- [ ] **Step 5: Commit** `feat(compliance): add audits and findings`.

### Task 12: Run it on Compose and kind, gateway, CI

**Files:**
- Create: `deploy/config/compliance.env` (`SPRING_DATASOURCE_URL=jdbc:postgresql://postgres:5432/compliance`,
  `SPRING_DATASOURCE_USERNAME=compliance`, `ESP_KAFKA_REPLICATION_FACTOR=1`, `KEYCLOAK_ADMIN_URL=http://keycloak:8080`)
- Modify: `deploy/compose/compose.services.yaml` (service `compliance` as provenance; depends on
  postgres, kafka, keycloak healthy; `COMPLIANCE_DB_PASSWORD`, `COMPLIANCE_CLIENT_SECRET`; gateway
  depends on it), Compose keycloak env (`COMPLIANCE_CLIENT_SECRET` for the realm placeholder), the
  Postgres init that creates role/DB `compliance` if Compose does not already (check
  `deploy/postgres`), `.env.example` (append `COMPLIANCE_DB_PASSWORD=`, `COMPLIANCE_CLIENT_SECRET=`
  with generated dev values by shell redirect; agents may not read `.env*`), `scripts/kind-secrets.sh`
  (`SECRET_KEYS`), `deploy/helm/esp/Chart.yaml` (alias `compliance`) + `values.yaml` (as provenance:
  `secretEnv: [COMPLIANCE_DB_PASSWORD, COMPLIANCE_CLIENT_SECRET]`, `waitFor` postgres, kafka,
  keycloak; `waitForDb` compliance), Keycloak Helm values if the realm secrets are passed there,
  `Tiltfile` (`SERVICES`), gateway `RouteConfig` (`Routes(supplierUrl, provenanceUrl, complianceUrl)`,
  route `/api/compliance/**`) + `application.yml` (`COMPLIANCE_URL`) + `deploy/config/gateway.env` +
  gateway route test, `Makefile` comments, `.github/workflows/*.yml` if they list services,
  `deploy/helm/esp/Chart.yaml` description.
- Test: gateway route test; `make chart-check`.

- [ ] **Step 1: Write the failing test** — gateway route test: `/api/compliance/rules` forwards to
  the compliance URL.
- [ ] **Step 2: Run** `./gradlew :services:gateway:test` — FAIL.
- [ ] **Step 3: Implement** the wiring above.
- [ ] **Step 4: Verify** `./gradlew :services:gateway:test` PASS; `make chart-check` PASS;
  `docker compose --env-file <dev env> up -d --build --wait` brings `compliance` healthy;
  `curl` through the gateway with an officer token `GET /api/compliance/rules` → 4 rules and
  `GET /api/compliance/auditors` → contains `auditor@demo.esp` (realm recreated: `down -v` first).
- [ ] **Step 5: Commit** `feat(deploy): run compliance on Compose and kind`.

### Task 13: Seed and smoke prove the chain

**Files:**
- Modify: `scripts/seed-demo.sh`, `scripts/smoke.sh`, `scripts/get-token.sh` only if a helper is needed
- Create: `scripts/kc-admin.sh` (small helpers: admin token from `KEYCLOAK_ADMIN_USER`/`_PASSWORD`,
  create user with role `supplier` and attribute `supplier_id`, delete user)

**Interfaces:**
- Seed: idempotent; after the provenance chain, resolve `auditor@demo.esp`'s id via
  `GET /api/compliance/auditors`, then schedule one LABOUR audit of SUP-002 (scope "Spinning mill
  labour practices", due today + 14 days) unless an open audit for SUP-002 with that standard exists.
- Smoke (all through the gateway, polling with a 30 s timeout per assertion):
  1. Officer reads 4 rules; `/rule-types` has 4.
  2. Officer registers, approves and certifies a throwaway supplier (as the existing smoke does),
     then `kc-admin.sh` creates a per-run user for it; `trap` deletes the user on exit.
  3. Officer schedules a LABOUR audit for it with the auditor id; auditor starts it, adds one
     CRITICAL and one MAJOR finding, closes FAILED.
  4. Supplier view of the throwaway: trust 30 (70 − 5 for the MEDIUM yield violation in step 5,
     which runs first, − 35 for the audit), status BANNED (from supplier's API); compliance has
     OPEN alerts `TRUST_SCORE_BELOW` and `SUPPLIER_BANNED` for it.
  5. Before step 3 (while still eligible): the per-run user creates 100 kg COTTON and transforms it
     into 120 kg YARN; a `YIELD_EXCEEDED` alert for that supplier appears. (Order the script so the
     transform happens before the ban.)
  6. A malformed message produced onto `supplier.events.v1` (via `docker compose exec kafka
     /opt/kafka/bin/kafka-console-producer.sh`, kind: `kubectl exec` as the existing consume helper
     does) appears on `supplier.events.v1.compliance-service-dlt`.

- [ ] **Step 1: Run** `make smoke` against the stack from Task 12 — the new checks FAIL (not written yet → write them first, then run: FAIL only where behaviour is missing).
- [ ] **Step 2: Implement** the seed and smoke changes.
- [ ] **Step 3: Verify** `make seed` twice (second run changes nothing) and `make smoke` twice in a
  row — all checks PASS both times (with `COMPOSE_ENV_FILES=<dev env>`).
- [ ] **Step 4: Commit** `test(smoke): prove the audit-failure chain end to end`.

### Task 14: ADRs and docs

**Files:**
- Create: `docs/adr/0023-compliance-rule-catalogue.md`, `0024-consuming-events.md`,
  `0025-audit-failure-choreography.md`, `0026-auditor-directory-keycloak-admin-api.md`
- Modify: `docs/adr/0014-trust-score-event-driven.md` (deltas, `TrustInput`, delta-0 rows, known gap
  removed), `docs/adr/README.md` index, `README.md` (compliance service, demo users' audit flow, new
  env vars, the chain), `services/compliance/README.md` if other services have one.

- [ ] **Step 1: Write** the ADRs from the template: 0023 option A vs DSL vs hard-coded (spec §4);
  0024 non-blocking retries vs blocking vs inbox, per-group retry topic names and why, idempotency
  per service, ordering under retries and the clamp error, retention −1 and the fresh-cluster caveat;
  0025 choreography vs orchestrator, no compensation because every step is a fact, the
  `affectsTrust` loop guard and the one-trust-hit-per-event rule, where phase 5's risk hop slots in;
  0026 Keycloak Admin API vs local auditor table, the `view-users`/`query-users` scope, cache and
  failure mode.
- [ ] **Step 2: Verify** links resolve (`grep -o '](docs/[^)]*)' README.md` paths exist) and
  `./gradlew check` is green for the whole build.
- [ ] **Step 3: Commit** `docs: add ADRs 0023-0026 and document compliance`.

## After the plan

Final whole-branch review, fix wave, push `feat/phase-3a-compliance`, PR body with the chain
diagram and verification evidence (Compose smoke ×2, `./gradlew check`, test timings). Update
memory: phase 3 split, 3a decisions, any new deferred gaps. Then the 3b spec (notifications, SSE,
`@Audited`).
