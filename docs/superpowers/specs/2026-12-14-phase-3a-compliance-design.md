# Phase 3a — Compliance service and the audit-failure chain: design

Date: 2026-12-14. Parent spec: `docs/superpowers/specs/2026-12-12-provenance-platform-rebuild-design.md`
(§5, §6.1–6.3, §10, §10a). Builds on phases 2a–2c (merged as PRs #2–#4): supplier service with the
event-driven trust score (ADR 0014), provenance ledger publishing `LedgerEventRecorded`, the Modulith +
Namastack outbox (ADR 0012), JSON Schema contracts (ADR 0013), the React SPA.

Items marked **(my call)** were decided by the designer, not the owner; the owner can overturn any of them.

## 1. Intent

Phase 3 makes the platform *react*. Until now services only publish facts; nobody reads them. Phase 3
adds a compliance service that turns those facts into judgements (rule violations, alerts), lets
auditors record audits, and closes the loop of the signature demo (parent spec §5 step 4): an auditor
fails the spinning mill on a labour audit, the trust score drops and the mill is banned, rules raise
alerts, and (in 3b) the officer gets a live notification.

Why it matters for this repo: it is a portfolio piece for backend interviews. 3a carries the
event-consumer talking points the project has been missing: idempotent consumers, retry topics and a
dead-letter topic, ordering trade-offs, read models built from other services' events, a typed rules
engine, and a multi-service flow by choreography with a guard against feedback loops.

### How phase 3 is split (my call, mirrors phase 2)

| PR | Scope |
|---|---|
| **3a (this doc)** | `compliance-service`: rule catalogue, rule evaluation, alerts, audits and findings; the first Kafka consumers (compliance and supplier); trust deltas for audits and rule violations; the audit-failure chain up to `AlertRaised`. APIs only. |
| 3b | `notification-service`: inbox, preferences, SSE through the gateway, email to Mailpit; `@Audited` and the action log. |
| 3c | Screens for rules, alerts, audits (officer, auditor, supplier), the notification bell; mockups first. |

Each gets its own spec and plan, written after the previous PR merges.

## 2. Goals, non-goals, anti-goals

**Goals**
- New `services/compliance` (Java, Spring Boot 4.2, Spring Data JDBC, Modulith), its own DB
  (`compliance`, already provisioned), wired into Compose, Helm/kind, Tilt, gateway, CI, seed and smoke
  like `provenance`.
- A fixed catalogue of rule types; officers create rule instances, set parameters and severity,
  enable or disable them (owner picked option A).
- Rules evaluated from supplier and provenance events and from a daily scan; violations recorded,
  `RuleViolated` and `AlertRaised` published.
- Alert workflow for officers: acknowledge, resolve, dismiss.
- Audit lifecycle: officer schedules and assigns, auditor starts, records findings, closes with an
  outcome; `AuditScheduled` and `AuditClosed` published.
- The platform's first Kafka consumers, with one shared convention: envelope validation, idempotent
  handling, retry topics, a dead-letter topic.
- Supplier consumes `AuditClosed` and `RuleViolated` and moves the trust score (closes the ADR 0014 gap).
- The chain runs end to end on Compose and kind and the smoke test proves it.

**Non-goals (later)**
- Notifications, SSE, email, `@Audited` (3b). Any screen (3c). Impact analysis UI (3c, using the
  existing provenance forward trace).
- Risk-ML hop of the chain (phase 5): `RiskScoreChanged` slots in between trust change and rule
  re-evaluation without changing anything built here.
- An expression language for rules (option B, rejected). Retroactive evaluation of new rules over
  past events. Evidence file uploads on findings (object store decision is phase 6; findings carry
  text evidence and links).
- Suppliers seeing alerts about themselves (officer-only in 3a) (my call).

**Anti-goals (would be a failure even if it works)**
- A redelivered or replayed event raises a second alert, a second violation or a second trust change.
- A rule reacting to a trust change can lower the trust score again (an endless loop down to 0).
- One bad message blocks a partition forever, or is silently dropped with no trace.
- An auditor can see or edit an audit not assigned to them; a supplier can see findings before the
  audit closes.
- A client can set a trust score, or close an audit as PASSED with a critical finding.

## 3. Constraints (inherited)

Spring Boot 4.2 / Spring Cloud 2026.0 / Modulith 2.2 / Testcontainers 2; Spring Data JDBC, not JPA
(ADR 0011); outbox = Modulith `externalization.mode=outbox` + Namastack (ADR 0012); JSON Schema
contracts with the shared envelope (ADR 0013); config only from env with defaults, one
`deploy/config/<service>.env` for Compose and Helm; every phase runs on Compose **and** kind; PR into
`main`, conventional commits, individual commits kept; ITs share one Spring context and singleton
containers (lesson from 2a).

## 4. Approaches considered

**Rule authoring (owner picked A)**

| | Approach | Trade-off |
|---|---|---|
| **A** | **Fixed catalogue of rule types in code; officers create instances with typed parameters and a severity** | **Picked.** Each type is a small, unit-tested class; parameters validated per type; safe (no user code runs); explainable violations. Adding a type needs a deploy. |
| B | Small expression language evaluated in the service | Most flexible; costs a parser, sandboxing, error messages, an editor; easy to get wrong in ways that matter (performance, injection). |
| C | Hard-coded rules with on/off and threshold only | Barely "authoring"; no story to tell. |

**Consumer failure handling (my call)**

| | Approach | Trade-off |
|---|---|---|
| **A** | **Spring Kafka non-blocking retries (`@RetryableTopic`): retry topics with back-off, then a DLT** | **Picked.** A failing message never blocks its partition; matches parent spec §6.2. Costs per-key ordering for retried messages, handled in §5.6. |
| B | Blocking retries in place (`DefaultErrorHandler` + back-off), then DLT | Keeps order, but one slow failure stalls every key on that partition. |
| C | Transactional inbox: store every message, process from the DB | Strongest guarantees; a second outbox-sized subsystem for little gain at this scale. |

## 5. Design

### 5.1 Data model (Postgres, Flyway, database `compliance`)

- `rule` — `id uuid`, `type` (catalogue code), `name`, `severity` (`LOW`, `MEDIUM`, `HIGH`,
  `CRITICAL`), `params jsonb`, `enabled`, `created_at`, `updated_at`, `version` (optimistic lock).
  Rules are never deleted (violations reference them); disable instead.
- `rule_violation` — `id uuid`, `rule_id`, `rule_version`, `params_snapshot jsonb` (so history
  explains itself after a rule changes), `supplier_id`, `source_event_id`, `dedupe_key`,
  `evidence jsonb`, `affects_trust`, `occurred_at`.
- `alert` — `id uuid`, `rule_id`, `violation_id`, `supplier_id`, `severity`, `title`, `dedupe_key`,
  `status` (`OPEN`, `ACKNOWLEDGED`, `RESOLVED`, `DISMISSED`), `note`, `raised_at`, `updated_at`,
  `updated_by`, `version`. Partial unique index on `(rule_id, dedupe_key) WHERE status IN ('OPEN',
  'ACKNOWLEDGED')`: at most one live alert per rule and subject, enforced by the database, safe across
  replicas.
- `audit` — `id uuid`, `supplier_id`, `site_id` (nullable), `standard` (e.g. `LABOUR`, `ENVIRONMENT`,
  `FAIR_TRADE`; code pattern like materials), `scope` text, `auditor_id` (Keycloak `sub`),
  `due_date`, `status` (`SCHEDULED`, `IN_PROGRESS`, `CLOSED`, `CANCELLED`), `outcome` (`PASSED`,
  `FAILED`, null until closed), `summary`, timestamps, `version`.
- `finding` — child of the audit aggregate: `id`, `category` (`LABOUR`, `HEALTH_SAFETY`,
  `ENVIRONMENT`, `TRACEABILITY`, `OTHER`), `severity` (`MINOR`, `MAJOR`, `CRITICAL`),
  `description`, `evidence` (text, links), `recorded_at`.
- Read models built from events (§5.5): `supplier_view` (`supplier_id`, `name`, `status`,
  `trust_score`, `last_event_at`), `certificate_view` (`certificate_id`, `supplier_id`, `standard`,
  `materials text[]`, `valid_to`, `status`).
- `yield_reference` — `input_material`, `output_material`, `input_unit`, `output_unit`,
  `min_yield`, `max_yield` (output per unit of input), seeded by Flyway for the demo chain
  (cotton→yarn 0.85–0.95 kg/kg, yarn→fabric, fabric→garment 0.55–0.83 pcs/m, …). Read-only API.
- `processed_event` — `(consumer, event_id)` primary key, `processed_at`: the idempotency record.
- Modulith + Namastack outbox tables, same DDL as supplier `V2`.

### 5.2 Rule catalogue

Each type is a class implementing one interface: its trigger (which event, or the daily scan), its
parameter record (validated with Bean Validation), its dedupe key, whether a violation affects trust,
and `evaluate(...) → Optional<Violation>`. `GET /rule-types` exposes code, description, trigger and a
JSON Schema of the parameters, so 3c can render the form without hard-coding it.

| Type | Trigger | Parameters | Violation when | Dedupe key | Affects trust |
|---|---|---|---|---|---|
| `YIELD_EXCEEDED` | `LedgerEventRecorded` (TRANSFORM) | `tolerancePercent` (0–100, default 5) | Σ outputs > Σ inputs × max yield × (1 + tolerance) | ledger event id | **yes** |
| `TRUST_SCORE_BELOW` | `TrustScoreChanged` | `threshold` (0–100) | new score < threshold and previous ≥ threshold | supplier id | no |
| `SUPPLIER_BANNED` | `SupplierBanned` | none | always | supplier id | no |
| `CERTIFICATE_EXPIRING` | daily scan of `certificate_view` | `withinDays` (1–365) | a VALID certificate's `valid_to` is within the window | certificate id | no |

- **Mass balance (my call on the arithmetic):** quantities are normalised inside one dimension
  (`g`, `kg`, `t` → kg; `m`; `m2`; `l`; `pcs`). The check runs only when all inputs share one
  dimension and all outputs share one; max yield is the largest `max_yield` among the
  `(input material, output material)` pairs present that have a reference row. If any of those is
  missing, the rule does not apply (recorded as a metric, not a violation). Leftovers of the same
  material (2b models them as outputs) count as outputs, which is correct for mass balance.
- **Feedback-loop guard:** only rules that judge a supplier's own behaviour (`YIELD_EXCEEDED`) set
  `affectsTrust`. Rules that react to trust or ban state never do, so a trust drop can never cause
  another trust drop. `TRUST_SCORE_BELOW` also fires only on the downward crossing, not on every
  change below the line. Stated in the ADR and pinned by a test.
- Several instances of one type may exist (e.g. `TRUST_SCORE_BELOW` at 50 MEDIUM and at 40 HIGH).
  Changes apply to events processed after the change; there is no retroactive evaluation.
- Flyway seeds one enabled instance of each type with demo-friendly parameters.

### 5.3 Violations and alerts

- A violation is always recorded (one per rule × source event, guaranteed by idempotent consumption)
  and always published as `RuleViolated`. An alert is raised only if no live alert exists for
  `(rule, dedupe_key)`; otherwise the violation is linked to the existing alert (my call: suppliers
  dropping 5 points at a time must not page the officer five times).
- The daily certificate scan has no source event, so it records each `(rule, certificate)` once: later runs
  add no violation, event or alert, even after an officer resolves or dismisses the alert.
- Alert actions (officer only), each an optimistic-locked state change with the acting user:
  `acknowledge` (OPEN → ACKNOWLEDGED), `resolve {note}` and `dismiss {reason}` (OPEN or
  ACKNOWLEDGED → terminal). Illegal transitions → 409 `invalid-transition`. No auto-resolve in 3a
  (my call).
- `AlertRaised` is published when a new alert is created (3b's notification service consumes it).

### 5.4 Audits

| Step | Endpoint (under `/api/compliance`) | Who | Rules |
|---|---|---|---|
| Schedule | `POST /audits` `{supplierId, siteId?, standard, scope, auditorId, dueDate}` | officer | Supplier known in `supplier_view` and not REJECTED; `auditorId` holds realm role `auditor`; `dueDate` today or later. → SCHEDULED, `AuditScheduled`. |
| Start | `POST /audits/{id}/start` | assigned auditor | SCHEDULED → IN_PROGRESS. |
| Record finding | `POST /audits/{id}/findings`, `DELETE /audits/{id}/findings/{fid}` | assigned auditor | Only while IN_PROGRESS. Max 50 findings (my call). |
| Close | `POST /audits/{id}/close` `{outcome, summary}` | assigned auditor | IN_PROGRESS → CLOSED. A CRITICAL finding forces `FAILED` (422 `outcome-not-allowed` otherwise). → `AuditClosed` with counts of findings by severity. |
| Cancel | `POST /audits/{id}/cancel` `{reason}` | officer | SCHEDULED or IN_PROGRESS → CANCELLED. No trust effect. |
| Read | `GET /audits?status=&supplierId=`, `GET /audits/{id}` | officer: all; auditor: assigned only; supplier: own, findings hidden until CLOSED | Not visible → 404. |

- **Auditor directory (my call):** `GET /auditors` (officer) lists users with realm role `auditor`
  through the Keycloak Admin REST API, using a new confidential client `esp-compliance` whose service
  account holds `realm-management` `view-users`. Cached for 5 minutes; Keycloak unavailable → 503.
  The same lookup validates `auditorId` on schedule. Rejected alternative: a local auditor table filled
  on first login, which would make a new auditor unassignable until they sign in once.
- **Trust deltas (supplier side, my call on numbers):** `AuditClosed` PASSED → +5; FAILED → −20,
  −10 per CRITICAL finding, −5 per MAJOR, total capped at −50. `RuleViolated` with `affectsTrust`
  → LOW −2, MEDIUM −5, HIGH −10, CRITICAL −20. With these numbers the demo's failed labour audit
  (one CRITICAL, one MAJOR) takes the mill from 70 to 35: below 40, so it is banned automatically.
  Policy lives in supplier's `TrustPolicy` (supplier owns the score); compliance only reports facts.

### 5.5 Events

Contracts in `libs/contracts`, standard envelope, key = supplier id, topic `compliance.events.v1`
(3 partitions), published through the outbox:

- `compliance.AuditScheduled` `{auditId, supplierId, siteId?, standard, auditorId, dueDate}`
- `compliance.AuditClosed` `{auditId, supplierId, standard, outcome, findings: {minor, major, critical}}`
- `compliance.RuleViolated` `{violationId, ruleId, ruleType, supplierId, severity, affectsTrust,
  sourceEventId, evidence}`
- `compliance.AlertRaised` `{alertId, ruleId, ruleType, supplierId, severity, title, violationId}`

Consumed:

| Consumer | Topic | Events used |
|---|---|---|
| compliance | `supplier.events.v1` | Registered, Approved, Rejected, Banned, Reinstated (→ `supplier_view`); CertificateVerified, CertificateExpired (→ `certificate_view`); TrustScoreChanged (→ view + rules); Banned (→ rules) |
| compliance | `provenance.events.v1` | LedgerEventRecorded TRANSFORM (→ rules); other ledger types skipped |
| supplier | `compliance.events.v1` | AuditClosed, RuleViolated with `affectsTrust` (→ `TrustScoreService.apply`) |

### 5.6 Consumer convention (platform-starter, used by compliance now, supplier now, notification in 3b)

- **Parsing:** the record value is deserialised as an `EventEnvelope` and validated against its JSON
  Schema from `libs/contracts`. An invalid envelope or an unknown event type or version is a poison
  message and goes straight to the DLT (not retryable). Unknown types are not skipped because a contract
  mismatch must stay visible and replayable instead of being lost silently.
- **Retries:** `@RetryableTopic`, 4 attempts with exponential back-off (1 s × 4), then `<topic>-dlt`;
  the DLT handler logs the event id, type and exception and increments a counter
  (`esp.events.dead_lettered`), so it shows up in Grafana in phase 7. Retry and DLT topics are
  **per consumer group** (`<topic>.<group>-retry-N`, `<topic>.<group>-dlt`), created by the consuming
  application with the source topic's partition count: with Spring Kafka's default shared names, two
  groups consuming one topic would read each other's retries.
- **Idempotency:** compliance writes `processed_event(consumer, event_id)` in the same transaction as
  the handler's effects; a duplicate key ends the transaction as a no-op. Supplier reuses its existing
  `trust_score_change.source_event_id` uniqueness (ADR 0014), which already makes `apply` replay-safe.
- **Ordering:** keys are supplier ids, so in the normal path a supplier's events arrive in order. A
  message that goes through a retry topic can be overtaken. Handlers are written to tolerate it:
  `supplier_view` updates only if the event's `occurredAt` is newer than `last_event_at`; rule triggers
  use the payload (previous and new score), not the view; trust deltas are additive. Clamping at 0 and
  100 makes deltas not strictly commutative; the error is bounded and accepted (ADR).
- **Bootstrap:** consumer groups start from `earliest`. Event topics are created with unlimited
  retention (my call: they are the system's history and tiny), so a new consumer can rebuild its read
  models. Kafka in Compose has no volume, so a Kafka restart without a database reset leaves read
  models stale; documented as a dev limitation, fixed by `down -v`.

### 5.7 The chain (choreography, no orchestrator)

```
auditor closes audit FAILED ──AuditClosed──▶ supplier: trust 70→35, below 40 → ban
supplier ──TrustScoreChanged, SupplierBanned──▶ compliance: TRUST_SCORE_BELOW, SUPPLIER_BANNED
compliance ──RuleViolated (affectsTrust=false), AlertRaised──▶ (3b: notification → officer)
```

Every step is a fact, not a reservation, so nothing needs compensating: a closed audit stays closed
even if a later step is slow. The ADR explains why choreography (each service owns its reaction;
no central coordinator to keep in sync) and what it costs (the flow is only visible in traces and in
the smoke test, so the smoke test asserts every hop with a timeout). The phase-5 risk hop slots in
after `TrustScoreChanged`.

### 5.8 Access control

Roles from the JWT (realm roles), supplier id from the `supplier_id` claim, auditor identity from
`sub`. Officer: rules (read, write), alerts (read, act), audits (schedule, cancel, read all), auditors,
yields. Auditor: audits assigned to them (read, start, findings, close); rule types and yields read.
Supplier: own audits (findings only once CLOSED). Everything else → 403, or 404 where existence would
leak (audits).

### 5.9 Platform wiring

- Gradle module `services/compliance`, package `com.ethicalsource.compliance`, Modulith modules
  `rules` (catalogue, evaluation), `alerts`, `audits`, `directory` (Keycloak auditor lookup),
  `views` (read models and their consumers), `events` (envelope mapping), `web` (advice).
  `ModularityTest` like the others.
- Consumer convention in `libs/platform-starter` (§5.6), behind auto-configuration that activates
  only when Spring Kafka is on the classpath and a listener uses it.
- Gateway route `/api/compliance/**`; Compose service + `deploy/config/compliance.env`; Helm values,
  Tilt resource; Keycloak realm: `esp-compliance` client with `view-users`; topics created by
  the producing application (`NewTopic` beans), as 2a/2b do on both Compose and kind.
- OpenAPI snapshot for compliance, checked in CI like the others (3c generates its client from it).
- `scripts/seed-demo.sh`: schedules a labour audit of the spinning mill (SUP-002) assigned to
  `auditor@demo.esp`, so the demo starts from an open audit.
- `scripts/smoke.sh`: on a throwaway supplier (registered, approved, certified by the smoke itself so
  the demo data stays clean), first a TRANSFORM over max yield raises `YIELD_EXCEEDED` (trust 70 → 65);
  then schedule → start → CRITICAL + MAJOR findings → close FAILED, and poll with a timeout for trust 30,
  status BANNED, alerts for `TRUST_SCORE_BELOW` and `SUPPLIER_BANNED`; a malformed message on
  `supplier.events.v1` lands on compliance's DLT.
- Tests: unit (each rule type, mass-balance arithmetic, audit state machine, trust policy), ITs on
  shared containers: duplicate delivery changes nothing, poison message → DLT, a handler failing twice
  then succeeding is processed once, out-of-order `TrustScoreChanged` keeps the newer view,
  concurrent alert raise for one key yields one alert, auditor visibility, Keycloak lookup against a
  real Keycloak container.
- ADRs: 0023 rule catalogue over a DSL; 0024 consuming events (retry topics + DLT, idempotency,
  ordering, retention); 0025 audit-failure flow by choreography and the feedback-loop guard; 0026
  auditor directory via the Keycloak Admin API. ADR 0014 updated with the audit and rule deltas.

## 6. Left to the builder

Exact package and class names; Flyway file split; problem-type URIs (follow 2a/2b); page sizes; the
seeded yield table's exact rows beyond the demo chain; retry back-off numbers as long as they are
config and tested; whether `@RetryableTopic` or `RetryTopicConfigurationSupport` beans express the
convention more cleanly (verify on Spring Kafka 4 with context7); how the smoke test injects a
malformed message (`kafka-console-producer` in the broker container, as the 2a smoke consumes).

## 7. Open items carried in

- Kind smoke and `tilt ci` have never run on this host (`fs.inotify.max_user_instances=128`, a host
  sysctl that is the owner's call). 3a relies on CI's kind job for kind verification unless the owner
  raises the limit.

## 8. Builder-check answers (all my calls)

1. **Trust events for a supplier that is not APPROVED.** The delta is applied whatever the status: the
   score is a record of history, not a gate (ADR 0014). Only an APPROVED supplier is auto-banned (as
   today). A rising score never reinstates; reinstating stays an officer decision. An event for an
   unknown supplier is not retryable and goes straight to the DLT, where it is visible.
2. **Variable deltas.** `TrustPolicy` takes a sealed `TrustInput` (`CertificateExpired`, `AuditClosed
   {outcome, minor, major, critical}`, `RuleViolated {severity}`) and returns the delta;
   `TrustScoreService.apply(supplierId, TrustInput, reason, sourceEventId)` replaces the cause-only
   signature. One `trust_score_change` row per source event, as now. A change that leaves the score
   where it was (clamped) still writes a history row with delta 0, so a replay is recognised as seen.
3. **Smoke supplier login.** The smoke creates a per-run Keycloak user through the Admin API (admin
   credentials already exist in `.env` and in the kind secret) with `supplier_id` set to the
   throwaway supplier it registered, so its provenance writes and the yield check never touch demo
   data. The user is deleted at the end of the run.
4. **Keycloak client.** `esp-compliance` copies `esp-provenance`: secret from
   `${COMPLIANCE_CLIENT_SECRET}` (in `.env.example`, `kind-secrets.sh`, Compose and Helm), service
   account with client roles `realm-management: view-users, query-users`. The lookup uses
   `GET /admin/realms/{realm}/roles/auditor/users` with `first`/`max` paging.
5. **Topic retention.** `retention.ms=-1` is added to the `NewTopic` beans of supplier, provenance and
   compliance, which also set `spring.kafka.admin.modify-topic-configs: true` so it holds whichever
   service starts first and on topics that already exist; stated in ADR 0024. The smoke's poison message goes
   on `supplier.events.v1` and is checked on compliance's DLT.
6. **Several trust-affecting rules on one event.** All rules for one source event are evaluated in one
   handler. At most one resulting violation keeps `affectsTrust = true` (the most severe), so one
   bad transform costs trust once, however many rule instances an officer created.
7. **Second downward crossing of a threshold.** While an alert for that rule and supplier is live, the
   new violation is linked to it, with no second alert. Once the officer resolves or dismisses it, the
   next crossing raises a new one. This is intended; the smoke uses a fresh supplier each run.
8. **Seeded audit's auditor.** The seed resolves `auditor@demo.esp`'s `sub` through
   `GET /api/compliance/auditors`. The realm file pins that user's id, because audits store it and must
   stay reachable when Keycloak is re-created and imports the realm again.

