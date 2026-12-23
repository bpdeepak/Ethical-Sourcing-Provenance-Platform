# Phase 3b — Notifications and Action Log Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** officers, auditors and suppliers get notified about events that concern them (inbox, live in the browser, email), and every officer, auditor or supplier decision is recorded in an append-only action log.

**Architecture:** A new `notification-service` consumes the existing Kafka topics and stores one row per event and audience. The inbox in Postgres is the source of truth; the live stream only tells the browser that something arrived, so a dropped connection loses nothing. `@Audited` lives in `libs/platform-starter` and publishes through each service's existing outbox to a new topic, which the notification service stores as the action log.

**Tech Stack:** Java 25, Spring Boot 4.2.0, Spring Data JDBC + `JdbcClient`, Flyway, Spring Kafka 4, Spring MVC `SseEmitter`, Spring Mail, Spring AOP, Postgres 18 `LISTEN/NOTIFY`, Testcontainers 2, Mailpit.

**Spec:** the Design section below, plus `docs/superpowers/specs/2026-12-12-provenance-platform-rebuild-design.md` (§5, §6.1–6.6) and `docs/superpowers/specs/2026-12-14-phase-3a-compliance-design.md` (§5.5–5.7).

**In short:** 13 tasks: 2 of preparation, 2 for `@Audited`, 6 for the service, 3 for deployment, proof and docs. APIs only; screens are 3c.

## Design

### What you decided
- All three roles get notifications. Email is on/off per user, and officers also set a minimum severity for email.

### Who is told what
- `compliance.AlertRaised` → all officers, kind `ALERT_RAISED`, with the alert's severity.
- `compliance.AuditScheduled` → the assigned auditor (`AUDIT_ASSIGNED`) and the supplier (`AUDIT_SCHEDULED`).
- `compliance.AuditClosed` → the supplier (`AUDIT_CLOSED`), with outcome and finding counts.
- `supplier.SupplierBanned` → the supplier (`SUPPLIER_BANNED`), with the reason.
- `compliance.RuleViolated` where `ruleType` is `CERTIFICATE_EXPIRING` → the supplier (`CERTIFICATE_EXPIRING`), from the evidence. Suppliers still never see alerts.
- Every other known event type is ignored. Unknown types go to the dead-letter topic, as in 3a.

### My calls, open to overrule
1. **Address audiences, not user lists.** A notification belongs to `OFFICER`, `SUPPLIER` + supplier id, or `USER` + Keycloak id. The reader's token decides what they see, so inbox and stream need no user lookup. Consequence: an officer who joins later sees older alerts as unread.
2. **The stream is a hint, the inbox is the truth.** On every connect the server sends `sync` with the unread count and the client reloads its inbox. This replaces `Last-Event-ID` replay, which can miss rows that commit out of order.
3. **Several replicas:** Postgres `LISTEN/NOTIFY`, sent in the transaction that stores the row. Rejected: Redis pub/sub (not transactional with the row) and one Kafka group per replica (group clean-up).
4. **Bearer token on the stream** through a fetch-based client in 3c; tokens never go in URLs. The server closes the stream when the token expires (15 min) and the client reconnects with a fresh one.
5. **Email is a queue in Postgres**, sent by a scheduled worker, so a Mailpit or Keycloak outage never blocks Kafka consumption. A crash between sending and recording can send one email twice.
6. **No email for old events.** The consumer reads topics from the beginning, so its first start would email the whole history. Events older than 1 hour go to the inbox only.
7. **Email defaults:** on, minimum severity `HIGH`. The minimum applies only to `ALERT_RAISED`, and never hides anything from the inbox.
8. **`@Audited` covers supplier and compliance decisions, not provenance writes:** the hash-chained ledger already records those. It is method-level only and logs successful actions, not refused ones.
9. **The action log stores user ids, not names or emails,** because the topic is kept forever. 3c can resolve names when it shows them.

### What the research found (each would have broken something)
- The gateway's HTTP client allows **5 connections per upstream** by default (checked in httpclient5 5.6.5). Each open stream holds one, so the sixth tab would hang. Task 11 raises it.
- The gateway already flushes `text/event-stream` responses (checked in gateway 5.1.0 source). Its 30 s read timeout applies between reads, so a 15 s heartbeat keeps the stream open.
- Envoy on kind cuts requests at about 15 s by default. An HTTPRoute `timeouts.request: 0s` turns that off.
- nginx buffers proxied responses. The response header `X-Accel-Buffering: no` turns that off for the stream.
- The transaction advisor runs at the lowest precedence, so an aspect cannot reliably run inside it. The `@Audited` aspect therefore opens the transaction itself and the service method joins it.
- Supplier's ITs take 836 s in the last local results because about 13 classes each start their own context and containers. CI's build job stops at 30 min and the whole build took 24 min, so a new service needs that time back.

## Global Constraints

- Branch `feat/phase-3b-notifications` from `main`. The owner opens and merges the PR. Individual conventional commits, no squash, subject ≤ 72 chars, no AI attribution anywhere.
- Spring Data JDBC / `JdbcClient` only, Jackson 3 (`tools.jackson.*`), Flyway owns every table. New versions only in `gradle/libs.versions.toml`.
- Check context7 before writing against: `SseEmitter`, Spring Boot 4.2 mail and HTTP client customizers, Spring Kafka 4, Modulith 2.2 externalization, Keycloak Admin REST user search, Envoy Gateway HTTPRoute timeouts.
- Package root `com.ethicalsource.notification`; modules `inbox`, `stream`, `email`, `directory`, `actions`, `web`. No cycles (`ModularityTest`).
- Consumer group `notification-service`; topics `compliance.events.v1`, `supplier.events.v1`, `actions.events.v1`; retry and dead-letter topics through the existing `RetryTopicsFactory`. `auto-offset-reset: earliest`, `spring.kafka.admin.modify-topic-configs: true`.
- `actions.events.v1`: 3 partitions, replication `ESP_KAFKA_REPLICATION_FACTOR`, `retention.ms=-1`, key = subject id, event type `actions.ActionRecorded` v1.
- Problem types (RFC 9457 via `PlatformException`): 400 `validation-failed`, 403 `forbidden`, 404 `not-found`, 429 `too-many-streams` with `Retry-After: 30`.
- Limits: heartbeat 15 s; 5 streams per user per replica; 100 queued events per stream; pages default 20, max 100; email 8 attempts, back-off 30 s doubling to 30 min; SMTP connect/read/write timeouts 5 s; email age limit 1 h. All durations overridable by env.
- One Spring context for every notification IT (`NotificationIT`). Target `:services:notification:test` < 4 min.
- Never log email addresses, tokens or message bodies. Agents may not read `.env*` files; append to `.env.example` without reading it, and stop and tell the owner if that is refused.
- Comments are one line and say why.

## Review Focus

1. **The browser reconnects after missing events:** they are in the inbox and in the `sync` count. Task 9, `StreamIT.reconnectSyncsMissedNotifications`.
2. **First start on a topic with months of history:** inbox filled, no emails. Task 10, `EmailIT.oldEventsAreNotEmailed`.
3. **A supplier or auditor asks for someone else's notification:** 404, and nothing on their stream. Tasks 7 and 9, `InboxVisibilityIT`, `StreamIT.onlyOwnAudience`.
4. **Six or more tabs or users stream at once:** ordinary requests to the service still answer. Task 11, `GatewayStreamIT.openStreamsDoNotStarveRequests`.
5. **The business action rolls back:** no action-log entry; and if the entry cannot be stored, the action rolls back too. Task 3, `AuditedAspectIT`.

---

### Task 1: Supplier ITs share one context

**Files:**
- Create: `services/supplier/src/test/java/com/ethicalsource/supplier/SupplierIT.java`
- Modify: supplier ITs whose `@SpringBootTest` properties are only the common three (issuer, JWK URI, OTel off), `.github/workflows/ci.yml`

**Interfaces:**
- Produces: `abstract class SupplierIT`, modelled on `ComplianceIT`: singleton Postgres, `mvc`, `jdbc`, `json`, role helpers, `@BeforeEach` reset.

- [ ] **Step 1:** Record the baseline: run `./gradlew :services:supplier:test --rerun`; note time and test count.
- [ ] **Step 2:** Move the ITs with common properties onto `SupplierIT`. Classes needing their own setup keep it: `KeycloakTokenIT`, `OutboxResilienceIT`, spy or mock beans, outbox-on. Group outbox-on ITs with equal properties on one second base.
- [ ] **Step 3:** Run it again. Expected: same test count, all pass, clearly faster. Do not weaken an assertion to get there.
- [ ] **Step 4:** Set the CI `build` job's `timeout-minutes` to 45 as headroom.
- [ ] **Step 5:** Commit `test(supplier): share one context across ITs`.

### Task 2: Close the 3a gaps this phase touches

**Files:**
- Create: `services/compliance/src/main/resources/db/migration/V4__violation_index_and_standard_digits.sql`
- Modify: `EnvelopeParser.java` (starter), `AuditorDirectory.java`, `CertificateExpiryScan.java`, `ScheduleAuditRequest.java`, `compliance.AuditScheduled.v1.json`, `compliance.AuditClosed.v1.json`, `frontend/openapi/compliance.json` (regenerated)

**Interfaces:**
- Produces: `EnvelopeParser.parse(@Nullable String)` throws `PoisonEventException` for null, a bad id or timestamp, and any contract-loading error. Audit standard pattern `^[A-Z][A-Z0-9_]{1,31}$` in schema, request and database. Material patterns stay as they are.

- [ ] **Step 1: Failing tests** — `EnvelopeParserTest`: null, a type containing `../`, and `occurredAt: "yesterday"` each give `PoisonEventException`. `AuditsApiIT`: scheduling with `SA8000` → 201. `ComplianceSchemaIT`: index on `rule_violation(rule_id, dedupe_key)` exists. `AuditorDirectoryIT`: loaded once, cache expired, Keycloak returns 500 → `list()` returns the old list; never loaded → still 503.
- [ ] **Step 2:** Run `./gradlew :libs:platform-starter:test :services:compliance:test`. Expected: the new tests fail.
- [ ] **Step 3: Implement.** The stale list is used for at most 1 hour after loading, with a warning in the log. Only `list()` falls back; the forced refresh inside `require()` for an unknown id still gives 503. Correct the Javadoc on `CertificateExpiryScan`: each rule and certificate is recorded once, not deduplicated by alert.
- [ ] **Step 4:** Run the same command. Expected: PASS.
- [ ] **Step 5:** Commit `fix(compliance): close the open gaps from phase 3a`.

### Task 3: `@Audited` and the action event

**Files:**
- Create: `libs/contracts/src/main/resources/schemas/actions.ActionRecorded.v1.json` and its sample
- Create (starter, package `com.ethicalsource.platform.auditing`): `Audited.java`, `ActionRecorded.java`, `AuditedAspect.java`, `AuditingAutoConfiguration.java`
- Modify: `EventTypes.java`, starter `build.gradle.kts` (AspectJ, spring-tx, Modulith events API as `compileOnly`), the auto-configuration imports file
- Test: contract test, `AuditedAspectIT.java`

**Interfaces:**
- Produces:
  - `EventTypes.ACTION_RECORDED = "actions.ActionRecorded"`
  - `@Audited(action = "supplier.ban", subjectType = "SUPPLIER", subjectId = "#id")`; `subjectId` is a SpEL expression over the parameters and `#result`.
  - `record ActionRecorded(UUID eventId, Instant occurredAt, String actorId, List<String> actorRoles, @Nullable String actorSupplierId, String action, String subjectType, String subjectId)`, `@Externalized("actions.events.v1::#{subjectId()}")`, with `Map<String, Object> payload()` (everything except `eventId` and `occurredAt`).
  - Schema: all payload fields required, `actorSupplierId` nullable, `action` pattern `^[a-z]+(\.[a-z-]+)+$`, no extra properties.

- [ ] **Step 1: Failing tests** — `AuditedAspectIT` with a small `@Transactional` test bean and a real database: success stores the row and publishes one event with actor, roles and subject; an exception in the method leaves no row and no event and reaches the caller unchanged; an exception from a synchronous event listener rolls the row back; a subject expression giving null fails and rolls back; no signed-in user → actor `system`.
- [ ] **Step 2:** Run `./gradlew :libs:contracts:test :libs:platform-starter:test`. Expected: FAIL.
- [ ] **Step 3: Implement.** `@Around` advice at `HIGHEST_PRECEDENCE + 2` (after `@EthicalCheck`), using a `TransactionTemplate` with default propagation, publishing after `proceed()` and before commit. The auto-configuration is active only when AspectJ, a transaction manager and Modulith events are present, so gateway and provenance are unaffected.
- [ ] **Step 4:** Run the same command plus `:services:provenance:compileJava :services:gateway:test`. Expected: PASS.
- [ ] **Step 5:** Commit `feat(platform): add @Audited and the action event`.

### Task 4: Record supplier and compliance actions

**Files:**
- Modify: `SupplierService`, `CertificateService`, `AlertService`, `AuditService`, `RuleService`; both `EnvelopeMapper`s and `EventsConfig`s; both `build.gradle.kts` (`spring-boot-starter-aspectj`)
- Test: `SupplierActionsIT.java`, `ComplianceActionsIT.java`

**Interfaces:**
- Consumes: Task 3.
- Produces these actions:
  - `SUPPLIER`: `supplier.register`, `.approve`, `.reject`, `.ban`, `.reinstate`, `.update-profile`, `.add-site`, `.update-site`, `.remove-site`
  - `CERTIFICATE`: `certificate.submit`, `.verify`, `.reject`
  - `RULE`: `rule.create`, `.update`
  - `ALERT`: `alert.acknowledge`, `.resolve`, `.dismiss`
  - `AUDIT`: `audit.schedule`, `.start`, `.add-finding`, `.remove-finding`, `.close`, `.cancel` (subject is always the audit id)

- [ ] **Step 1: Failing tests** — one parameterised IT per service calls every endpoint above and expects exactly one `ActionRecorded` with the right action, subject and actor, valid against the schema. A refused call (403) and an illegal transition (409) record nothing. An automatic ban by the trust policy records nothing.
- [ ] **Step 2:** Run `./gradlew :services:supplier:test --tests '*ActionsIT' :services:compliance:test --tests '*ActionsIT'`. Expected: FAIL.
- [ ] **Step 3: Implement.** Annotate the methods, map `ActionRecorded` through `payload()`, declare the topic in both `EventsConfig`s like the existing ones.
- [ ] **Step 4:** Run `./gradlew :services:supplier:check :services:compliance:check`. Expected: PASS.
- [ ] **Step 5:** Commit `feat: record who did what in supplier and compliance`.

### Task 5: Notification service skeleton and schema

**Files:**
- Create: `services/notification/` with `build.gradle.kts` (as compliance, without the outbox modules; add mail), `NotificationApplication`, clock and scheduling config, `application.yml`, `db/migration/V1__notification.sql`
- Modify: `settings.gradle.kts`
- Test: `NotificationIT.java` (base), `NotificationSchemaIT`, `ModularityTest`, `OpenApiSnapshotIT` (writes `frontend/openapi/notification.json`)

**Interfaces:**
- Produces tables:
  - `notification`: `id uuid PK`, `source_event_id uuid`, `audience_type` (`OFFICER`, `SUPPLIER`, `USER`), `audience_key text NOT NULL` (empty for officers), `kind`, `severity` nullable, `title`, `body`, `subject_type`, `subject_id`, `supplier_id` nullable, `occurred_at`, `created_at`. Unique `(source_event_id, audience_type, audience_key)`; index `(audience_type, audience_key, created_at DESC)`.
  - `notification_read`: PK `(user_id, notification_id)`, `read_at`.
  - `preference`: `user_id PK`, `email_enabled`, `min_severity`, `updated_at`.
  - `email_job`: `notification_id PK`, `status` (`PENDING`, `DONE`, `FAILED`), `attempts`, `next_attempt_at`.
  - `email_sent`: PK `(notification_id, user_id)`, `sent_at`.
  - `action_log`: `event_id PK`, the event's fields, `occurred_at`, `recorded_at`; append-only triggers as in provenance `V2__ledger.sql`.
- `NotificationIT`: singleton Postgres, Kafka, Keycloak (realm import) and Mailpit, plus the role and `publish` helpers of `ComplianceIT`. Its reset must disable and re-enable the `action_log` triggers.

- [ ] **Step 1: Failing tests** — a duplicate `(source_event_id, audience)` is refused; bad enum values are refused; updating, deleting or truncating `action_log` fails; health is UP while Mailpit is unreachable.
- [ ] **Step 2:** Run `./gradlew :services:notification:test`. Expected: FAIL.
- [ ] **Step 3: Implement.** Set `management.health.mail.enabled: false`; an email outage must not take the inbox down.
- [ ] **Step 4:** Run `./gradlew :services:notification:check`. Expected: PASS.
- [ ] **Step 5:** Commit `feat(notification): add the service skeleton and schema`.

### Task 6: Turn events into notifications

**Files:**
- Create (package `inbox`): `Audience.java`, `NotificationKind.java`, `NewNotification.java`, `NotificationCatalogue.java`, `NotificationStore.java`, `NotificationEventsListener.java`
- Test: `NotificationCatalogueTest`, `NotificationEventsIT`

**Interfaces:**
- Produces:
  - `record Audience(Type type, String key)` with `officers()`, `supplier(String)`, `user(String)`
  - `NotificationCatalogue.from(IncomingEvent): List<NewNotification>` — pure, holds all wording, empty for ignored types
  - `NotificationStore.add(NewNotification): Optional<UUID>` — `ON CONFLICT DO NOTHING`; for a new row also runs `pg_notify('esp_notification', id)` and inserts the `email_job` when `occurredAt` is within the age limit

- [ ] **Step 1: Failing tests** — the catalogue test covers every rule in "Who is told what", including `RuleViolated` of another type → nothing. IT: `AuditScheduled` gives two rows; the same event twice still gives two; an unknown type lands on `compliance.events.v1.notification-service-dlt` and the next event is processed; an event 2 hours old gives a row and no `email_job`.
- [ ] **Step 2:** Run `./gradlew :services:notification:test --tests '*Catalogue*' --tests '*NotificationEvents*'`. Expected: FAIL.
- [ ] **Step 3: Implement.** One listener method per topic, as `SupplierEventsListener`; all rows for one event in one transaction.
- [ ] **Step 4:** Run the same command. Expected: PASS.
- [ ] **Step 5:** Commit `feat(notification): turn events into notifications`.

### Task 7: Inbox and preferences API

**Files:**
- Create: `inbox/{InboxQueries,InboxService,PreferenceService}.java`, `inbox/web/{InboxController,PreferenceController,NotificationResponse,...}.java`
- Test: `InboxApiIT`, `InboxVisibilityIT`, `PreferencesApiIT`

**Interfaces:**
- Produces:
  - `Audience.of(CurrentUser): Set<Audience>` — officer role → officers; supplier role with a supplier id → that supplier; always the user's own id
  - `GET /api/notifications?unread=&page=&size=` (newest first), `GET /api/notifications/unread-count` → `{unread}`
  - `POST /api/notifications/{id}/read` → 204, repeatable
  - `POST /api/notifications/read-all` `{before}` → 204; marks only rows with `createdAt <= before`, so one arriving meanwhile stays unread
  - `GET`/`PUT /api/notifications/preferences` `{emailEnabled, minSeverity}`; `minSeverity` is null for non-officers and 400 if they send one
  - `NotificationResponse {id, kind, severity, title, body, subjectType, subjectId, supplierId, occurredAt, createdAt, read}`

- [ ] **Step 1: Failing tests** — each role sees only its own; SUP-003 marking SUP-002's row → 404; one officer's read state does not affect another's; `read-all` leaves a newer row unread; defaults without a saved row are `true` and `HIGH`; a `service` token → 403; page size 101 → 400.
- [ ] **Step 2:** Run `./gradlew :services:notification:test --tests '*Inbox*' --tests '*Preferences*'`. Expected: FAIL.
- [ ] **Step 3: Implement.**
- [ ] **Step 4:** Run the same command. Expected: PASS.
- [ ] **Step 5:** Commit `feat(notification): add the inbox and preferences API`.

### Task 8: Action log

**Files:**
- Create (package `actions`): `ActionEventsListener.java`, `ActionLog.java`, `web/{ActionController,ActionResponse}.java`
- Test: `ActionLogIT`

**Interfaces:**
- Produces: `GET /api/actions?actorId=&action=&subjectType=&subjectId=&page=&size=` (officers only, newest first). No write endpoint.

- [ ] **Step 1: Failing tests** — a consumed event appears once even when delivered twice; each filter works; auditor and supplier → 403.
- [ ] **Step 2:** Run `./gradlew :services:notification:test --tests '*ActionLog*'`. Expected: FAIL.
- [ ] **Step 3: Implement,** with the event id primary key as the duplicate guard.
- [ ] **Step 4:** Run the same command. Expected: PASS.
- [ ] **Step 5:** Commit `feat(notification): store and serve the action log`.

### Task 9: Live stream

**Files:**
- Create (package `stream`): `StreamRegistry.java`, `ClientStream.java`, `NotificationSignal.java`, `StreamLifecycle.java`, `web/StreamController.java`
- Test: `StreamRegistryTest`, `StreamIT` (real port, JDK `HttpClient`)

**Interfaces:**
- Consumes: `Audience.of`, `InboxQueries`, the `esp_notification` channel.
- Produces: `GET /api/notifications/stream` (`text/event-stream`, `Cache-Control: no-store`, `X-Accel-Buffering: no`) sending `sync` `{unread}` first, `notification` with a `NotificationResponse`, and a comment every 15 s. Gauge `esp.notifications.streams`.

- [ ] **Step 1: Failing tests** — `StreamIT`: `sync` comes first; a new event arrives within 5 s; `onlyOwnAudience`; `reconnectSyncsMissedNotifications`; the stream ends when the token expires; the sixth stream of one user → 429; the gauge returns to 0 after the client disconnects; after `pg_terminate_backend` on the listening connection, open streams get a new `sync` and later events still arrive. `StreamRegistryTest`: a client that never reads fills its queue and is closed without delaying another client.
- [ ] **Step 2:** Run `./gradlew :services:notification:test --tests '*Stream*'`. Expected: FAIL.
- [ ] **Step 3: Implement:**
  - Register the stream first, then count unread and send `sync`, so nothing falls between the two.
  - One writer (virtual thread) and one bounded queue per stream; only the writer touches the emitter. A full queue closes the stream.
  - `NotificationSignal` holds one connection outside the pool, reconnects with back-off, and sends `sync` to every stream after reconnecting.
  - `StreamLifecycle` closes all streams before the web server's graceful stop, so a deploy does not wait for them.
- [ ] **Step 4:** Run the same command three times. Expected: PASS each time.
- [ ] **Step 5:** Commit `feat(notification): push notifications over SSE`.

### Task 10: Email

**Files:**
- Create: `directory/{Recipient,RecipientDirectory,KeycloakUsersClient,DirectoryConfig}.java`, `email/{EmailJobs,EmailWorker,EmailComposer}.java`
- Modify: `deploy/keycloak/realm-esp.json` (client `esp-notification`, copied from `esp-compliance`, secret `${NOTIFICATION_CLIENT_SECRET}`), test realm secrets wherever the realm is imported
- Test: `RecipientDirectoryIT`, `EmailIT`, `EmailComposerTest`

**Interfaces:**
- Produces:
  - `record Recipient(String userId, String email)`; `RecipientDirectory.find(Audience): List<Recipient>` — enabled users with a verified email; officers by realm role, suppliers by the `supplier_id` attribute (compare the returned value exactly), users by id
  - `EmailWorker` every 5 s: claim due jobs with `FOR UPDATE SKIP LOCKED` by moving `next_attempt_at` 2 min ahead and commit; then look up, filter by preference, send, and record each address's user in `email_sent`
  - Counter `esp.notifications.email_failed`; sender from `ESP_MAIL_FROM`, default `no-reply@demo.esp`

- [ ] **Step 1: Failing tests** — a `HIGH` alert reaches the officer in Mailpit and a `MEDIUM` one does not; email off → none; an auditor gets `AUDIT_ASSIGNED` whatever the severity setting; `oldEventsAreNotEmailed`; SMTP down then up → delivered once; the first of two recipients succeeds and the second fails → the retry sends only the second; 8 failures → `FAILED` and the counter moves; two workers at once send one email. `SUP-001` does not match a user of `SUP-0010`. Composer: line breaks in a title cannot add a header.
- [ ] **Step 2:** Run `./gradlew :services:notification:test --tests '*Email*' --tests '*Recipient*'`. Expected: FAIL.
- [ ] **Step 3: Implement.** Plain text, one message per recipient so addresses are never shared. No HTTP or SMTP call inside a database transaction. Follow compliance's `DirectoryConfig` for the token.
- [ ] **Step 4:** Run `./gradlew :services:notification:check` and compliance's `*AuditorDirectoryIT` (shared realm file). Expected: PASS; note the total test time.
- [ ] **Step 5:** Commit `feat(notification): email notifications by preference`.

### Task 11: Gateway, Compose and kind

**Files:**
- Create: `deploy/config/notification.env`
- Modify: gateway `RouteConfig` and `application.yml`, `deploy/config/gateway.env`, `compose.infra.yaml`, `compose.services.yaml`, `.env.example` (`NOTIFICATION_CLIENT_SECRET`), `scripts/kind-secrets.sh`, `scripts/kind-deploy.sh`, `deploy/helm/esp/{Chart.yaml,values.yaml,templates/keycloak.yaml}`, `deploy/helm/service/templates/httproute.yaml`, `Tiltfile`, `Makefile` comment, any workflow that lists services
- Test: `GatewayRoutingIT`, new `GatewayStreamIT`

**Interfaces:**
- Produces: gateway routes `/api/notifications/**` and `/api/actions/**` → `NOTIFICATION_URL`; HTTP client pool of 200 connections per upstream and 500 in total; optional chart value `route.streamPaths`, rendered as a second rule with `timeouts.request: 0s`.

- [ ] **Step 1: Failing tests** — both routes forward. `GatewayStreamIT`: an event written upstream arrives while the upstream response is still open; with 10 streams open, an ordinary request answers within 2 s (`openStreamsDoNotStarveRequests`).
- [ ] **Step 2:** Run `./gradlew :services:gateway:test`. Expected: FAIL, the second on the pool limit.
- [ ] **Step 3: Implement.** Pool sizes through a `ClientHttpRequestFactoryBuilderCustomizer`. Set the chart's `streamPaths` to `/api/notifications/stream` on the gateway.
- [ ] **Step 4: Verify** — gateway tests and `make chart-check` pass. On an isolated Compose stack (see `HANDOFF.md`, Gotchas), all services are healthy and `curl -N` with an officer token stays open for 90 s with heartbeats, through both the gateway port and the frontend port.
- [ ] **Step 5:** Commit `feat(deploy): run notifications on Compose and kind`.

### Task 12: Prove it end to end

**Files:**
- Modify: `scripts/smoke.sh`; `scripts/kc-admin.sh` only if the smoke user has no verified email

**Interfaces:**
- Consumes: the existing 3a chain in the smoke (throwaway supplier, yield violation, failed audit, ban).

- [ ] **Step 1: Write the checks,** each polling up to 30 s:
  - The officer's stream, opened before the chain through the API base, receives an `ALERT_RAISED` for the throwaway supplier.
  - The auditor's inbox has `AUDIT_ASSIGNED` for that audit; the supplier's has `AUDIT_CLOSED` and `SUPPLIER_BANNED`, and no `ALERT_RAISED`.
  - Mailpit holds an email to the officer about `SUPPLIER_BANNED` for that supplier (read inside the container, Compose and kind).
  - `/api/actions` has `audit.close` by the auditor and `supplier.approve` by the officer; the supplier gets 403.
  - Background streams are closed in the existing exit trap.
- [ ] **Step 2: Verify** on a fresh isolated stack: `make seed` twice, then `make smoke` twice. Expected: every check passes both times. Remove only that stack afterwards.
- [ ] **Step 3:** Commit `test(smoke): prove notifications end to end`.

### Task 13: ADRs and docs

**Files:**
- Create: `docs/adr/0027-notification-audiences-and-inbox.md`, `0028-live-updates-over-sse.md`, `0029-audited-action-log.md`
- Modify: `docs/adr/README.md`, `README.md`, `docs/architecture/overview.md`

- [ ] **Step 1: Write.** 0027: audiences or user lists, the email queue, the age limit, possible duplicate emails. 0028: SSE or WebSocket or polling, inbox as truth, `LISTEN/NOTIFY`, the settings at each proxy, token expiry. 0029: outbox publication, transaction order, what is not logged and why. README: endpoints, `NOTIFICATION_CLIENT_SECRET`, re-creating Keycloak on an existing stack, Mailpit now in use.
- [ ] **Step 2: Verify** links resolve and `./gradlew check` is green; record the total time.
- [ ] **Step 3:** Commit `docs: add ADRs 0027-0029 and document notifications`.

## Known limits after 3b

- Browsers allow about 6 HTTP/1.1 connections per site, so 3c should share one stream between tabs.
- Marking something read in one tab does not update another until it reloads.
- Cancelling an audit notifies nobody: compliance publishes no event for it.
- kind can only be verified in CI, because of this machine's inotify limit.

## Sources

- [Envoy Gateway: HTTPRoute timeouts](https://gateway.envoyproxy.io/docs/api/gateway_api/httproute/) and [FAQ on streaming](https://gateway.envoyproxy.io/docs/troubleshooting/faq/)
- [Spring Framework #33421: SseEmitter deadlock on disconnect](https://github.com/spring-projects/spring-framework/issues/33421), the reason for one writer per stream
- [Spring Cloud Gateway #3378: no per-route read timeout in WebMVC](https://github-redirect.dependabot.com/spring-cloud/spring-cloud-gateway/issues/3378)
