# Ethical Sourcing & Provenance Platform — Rebuild Design

Status: draft for approval · Date: 2026-12-12 · Owner: Deepak B P

## 1. Intent

Rebuild the 3rd-year Spring microservices project into a portfolio piece for backend + AI/ML
software-engineer interviews. The point is to **show understanding**: every component must solve a
real problem in the domain and come with a defensible "why this, why not the alternative" answer.

The domain: a platform that traces a product's lineage from raw material to finished good and keeps
it ethical — supplier trust, certifications, audits, compliance rules — with a public consumer view.

### What exists today (summary of the audit)

The 2025 version has Eureka, a gateway, Feign and Zipkin wired up, but the domain is a stub:
trace-back was never built (`parentAssetId` is stored, never traversed), the ledger doesn't record
which supplier shipped what, custom annotations / async audit / multi-tenancy / Swagger / K8s are
absent, the client sets its own trust score, `docker-compose.yml` cannot boot, and tests are thin.
The rebuild starts fresh; old code stays in git history.

## 2. Goals, non-goals, anti-goals

**Goals**
- A domain deep enough that the microservice boundaries, events and consistency patterns are
  *needed*, not decorative.
- Backend depth first (distributed-systems patterns), AI/ML a close second (including a model
  trained and evaluated by the owner), frontend polished and intuitive.
- One command brings the whole product up locally with seeded, realistic demo data.
- A production-like Kubernetes deployment, maintained alongside Compose from the first phase.
- Testing at every level, run in CI.
- An Architecture Decision Record (ADR) for every significant choice.

**Non-goals**
- Always-on free cloud hosting of the full stack (free tiers can't hold it; accepted).
- Real KYC providers, payments, real email delivery (use a local mail catcher).
- Blockchain. Tamper-evidence is done with a hash chain; the ADR explains why.
- Multi-region, horizontal autoscaling beyond a demo.

**Anti-goals** (would make it a failure even if it works)
- Technology the owner can't justify in an interview ("Kafka because microservices use Kafka").
- Services that are thin CRUD wrappers with no real logic.
- AI features that are a single unvalidated prompt with no evaluation or guardrails.
- A demo that needs manual steps or breaks on a fresh clone.

## 3. Constraints

- Dev machine: 8 cores, 31 GB RAM, no GPU, Linux, Docker 29 + Compose v5, JDK 25, Node 26.
  The full Compose stack should fit in ~12 GB RAM; the kind cluster in ~14 GB.
- LLMs via free-tier APIs only (Gemini primary, Groq fallback, Ollama optional for offline).
  Free quotas are small and change — all LLM calls must be rate-limited, cached where sensible,
  and degrade gracefully.
- ML must train on CPU in minutes.
- Public, MIT-licensed GitHub repo; no secrets committed (`.env.example` only).

## 4. Approaches considered

| | Approach | Trade-off |
|---|---|---|
| 1 | Classic Spring Cloud on Compose (Eureka, Config Server, Gateway) | Familiar, matches old syllabus. Hard to defend running Eureka when the platform already does discovery; no production-like deployment story. |
| 2 | Kubernetes only (kind, Gateway API, Helm, Argo CD, Tilt) | Closest to industry. Anyone cloning needs a cluster to see anything; slower inner loop; ~10–12 GB RAM. |
| **3** | **Compose for dev + reviewers, Kubernetes as showcase** — no Eureka/Config Server; platform does discovery; Spring Cloud Gateway kept for app-level edge concerns | **Chosen by owner.** Two deployment descriptions to keep in step. Interview line: "discovery belongs to the platform; I'd reach for Eureka on bare VMs." |

## 5. Users and core journeys

| Role | Auth | Main journeys |
|---|---|---|
| Brand compliance officer | Keycloak | Onboard/approve suppliers, author compliance rules, watch risk dashboard, investigate alerts, run "impact analysis" (forward trace), ask the AI assistant questions |
| Supplier | Keycloak | Maintain profile, upload certificates (AI extracts fields, human confirms), record events: harvest/extract, transform (N inputs → M outputs), ship, receive |
| Auditor | Keycloak | See assigned audits, record findings with evidence, close audits (moves trust score) |
| Consumer | Public, no login | Scan QR / open product link → journey page: map of steps, certifications, ethics summary, "verify integrity" badge |

**Signature demo flow** (the README video and the interview walkthrough follow this):
1. Supplier uploads a Fair Trade certificate → AI extracts issuer, scope, expiry → supplier confirms.
2. Suppliers record cotton harvest → spinning → weaving → garment → shipment to brand.
3. Consumer opens the garment's QR page and sees the full journey, verified.
4. Auditor fails the spinning mill on a labour audit → trust score drops, rule engine raises an
   alert, ML risk score jumps with SHAP reasons, forward trace lists every affected finished good,
   officer gets a live notification.
5. Officer asks the assistant "which garments shipped this month contain cotton from suppliers with
   failed labour audits?" and gets a grounded answer with links.

## 6. Architecture

### 6.1 Services

| Service | Language | Owns (its own Postgres DB/schema) | Notes |
|---|---|---|---|
| `gateway` | Java / Spring Cloud Gateway (server-webmvc) | — | Single entry. JWT validation, rate limiting (Redis), routing, CORS, request-id. Serves as a light BFF where a page needs data from two services. |
| `supplier-service` | Java | Suppliers, sites (with lat/long), certificates, trust score + history, ban status | Trust score is **only** changed by domain events (audit closed, rule violation, cert expiry), never by clients. Auto-ban below threshold. |
| `provenance-service` | Java | Assets (batches/lots), lineage edges, ledger events with hash chain | Transformations are N→M. Trace back/forward via recursive CTEs. Ledger is append-only; each event stores `prevHash` + `hash`; integrity check endpoint. Calls supplier-service synchronously to reject events from banned suppliers. |
| `compliance-service` | Java | Rules, rule evaluations, alerts, audits, findings | Consumes ledger/supplier events, evaluates rules, raises alerts, manages audit lifecycle, emits `AuditClosed`. Hosts the custom-annotation work (§6.6). |
| `document-ai-service` | Java / Spring AI | Uploaded documents (object storage), extraction results, embeddings (pgvector) | Certificate extraction (multimodal LLM, strict JSON schema, human-in-the-loop), RAG Q&A assistant with tool calling over the other services' read APIs. Exposes those tools as an MCP server too. |
| `risk-ml-service` | Python / FastAPI | Feature snapshots, model registry (MLflow) | Supplier risk score (LightGBM) + SHAP explanations; anomaly detection on ledger events (Isolation Forest). Consumes events to build features; emits `RiskScoreChanged`, `AnomalyDetected`. |
| `notification-service` | Java | Notification inbox, preferences | Consumes alerts/events, pushes to the browser over SSE (via gateway), sends email to a local Mailpit. |
| Keycloak | — | Users, roles, realm | Realm export committed; seeded demo users per role. |

### 6.2 Communication

- **Synchronous** (need an answer now): Spring `@HttpExchange` HTTP service clients (OpenFeign is
  feature-complete; ADR). Timeouts, retries and circuit breakers on every client (Resilience4j or
  Spring Framework 7 resilience annotations — builder verifies which is cleaner on Boot 4.2).
  Service-to-service calls carry a client-credentials token from Keycloak.
- **Asynchronous** (facts others react to): Kafka 4.x in KRaft mode. Events published via the
  **transactional outbox** (Spring Modulith event publication registry, externalized to Kafka) so a
  DB commit and its event can't diverge. Consumers are **idempotent** (processed-event table keyed
  by event id). Failed messages go to a retry topic then a dead-letter topic, visible in Grafana.
- **Event contracts**: JSON with a versioned envelope (`eventId`, `type`, `version`, `occurredAt`,
  `traceparent`, `payload`). Schemas live in a shared `contracts` module (JSON Schema) and are
  checked by contract tests. (Avro + schema registry considered; ADR says why not for now.)

Core events: `SupplierRegistered`, `SupplierBanned`, `TrustScoreChanged`, `CertificateVerified`,
`CertificateExpired`, `LedgerEventRecorded`, `RuleViolated`, `AlertRaised`, `AuditClosed`,
`RiskScoreChanged`, `AnomalyDetected`.

### 6.3 Key consistency flow — audit failure (saga by choreography)

`compliance` closes audit as FAILED → outbox → `AuditClosed` → `supplier` lowers trust score,
maybe bans → `TrustScoreChanged`/`SupplierBanned` → `risk-ml` rescores → `RiskScoreChanged` →
`compliance` re-evaluates rules → `AlertRaised` → `notification` pushes to the officer.
Every hop is visible as one trace in Grafana Tempo. A forward-trace of affected goods is computed
on demand by `provenance`.

### 6.4 Data

- PostgreSQL 18, one database per service (separate DBs in one Postgres container locally; ADR
  covers why shared-instance/separate-DB is fine for dev). Flyway migrations. No `ddl-auto`.
- Lineage: relational tables + recursive CTEs (Neo4j and Apache AGE considered; ADR — keep one
  datastore, CTEs suffice at this scale, show the query plan).
- pgvector in `document-ai` for RAG embeddings.
- Object storage for uploads: MinIO (S3 API) locally.
- Redis: gateway rate limiting and LLM response cache.
- Optimistic locking (`@Version`) on aggregates that are updated concurrently (trust score).

### 6.5 Security

- Keycloak (OIDC). SPA uses Authorization Code + PKCE. Gateway validates JWTs; services are
  resource servers too (defence in depth) and enforce role/ownership rules (a supplier can only
  write its own events).
- Public consumer endpoints are read-only, rate-limited, and expose only consumer-safe fields.
- Uploads: size/type limits, stored outside the DB, scanned for type mismatch.
- LLM safety: extracted document text is treated as untrusted data (delimited, never in the system
  prompt), extraction call has no tools, output forced to a JSON schema and validated in code,
  extracted fields never change a score without human confirmation, optional prompt-guard
  pre-filter. Assistant tools are read-only and scoped to the caller's role.
- Secrets from `.env` (Compose) / Kubernetes Secrets; `.env.example` committed.

### 6.6 Custom annotations (kept from the original brief, given real jobs)

- `@EthicalCheck` (method level, AOP): before a ledger write, verifies the acting supplier is not
  banned and holds a valid certificate for the material; throws `ComplianceViolationException`
  → RFC 9457 problem response.
- `@Audited` (class/method level): records who-did-what into an append-only audit log via an
  outbox event. Both annotations have focused unit tests and are documented in an ADR.

### 6.7 AI features (`document-ai-service`, Spring AI 2.0.x)

1. **Certificate extraction**: PDF/image → Gemini Flash (multimodal) → strict schema (issuer,
   standard, scope, holder, valid from/to, certificate number) → validation → supplier confirms
   or edits → `CertificateVerified`.
2. **Supplier risk narrative**: summarises audit findings, alerts, certificates and the ML score +
   SHAP reasons into a short readable brief for the officer. Cached; regenerated on change.
3. **Compliance assistant (RAG + tools)**: answers natural-language questions using tool calls to
   read APIs (trace, supplier search, alerts) plus RAG over uploaded documents and rule text.
   Answers cite their sources. The same tools are exposed as an MCP server.
4. **Evaluation**: a golden set of certificates (synthetic, generated with known ground truth) and
   Q&A pairs; field-level accuracy for extraction, Spring AI evaluators (relevancy, fact-checking)
   for the assistant, promptfoo red-team cases for prompt injection. Run on demand and in a
   nightly CI job (not on every PR — free quota).
5. **Provider abstraction**: Gemini primary, Groq fallback, Ollama (Gemma 4 E4B) for offline
   demo. Rate limiting + caching + "AI unavailable" UI state.

### 6.8 ML (`risk-ml-service`, Python 3.13, uv, FastAPI, LightGBM, SHAP, MLflow)

- **Synthetic data generator** (seeded, documented assumptions) producing suppliers, sites,
  audits, certificates and ledger events with planted risk patterns; optionally enriched with
  country-level public indicators (Global Slavery Index, World Bank WGI — licences checked first).
- **Supplier risk model**: LightGBM classifier on supplier features (audit history, cert coverage,
  country risk, upstream supplier risk, event anomalies). Baseline (logistic regression) first;
  report AUC/PR-AUC/calibration; SHAP top reasons per prediction.
- **Anomaly detection**: Isolation Forest on ledger events (impossible travel times, mass-balance
  violations where outputs exceed inputs, unusual volumes).
- **Upstream risk propagation**: risk flows from upstream suppliers via the lineage graph
  (simple propagation first; GNN is an explicit stretch goal).
- **MLOps**: MLflow tracks experiments and holds the model registry; the service loads the
  "production" alias at startup; a reproducible `train` command; model card in the repo.
  The same model exported to ONNX as an ADR'd option for in-JVM scoring (stretch).

### 6.9 Observability

OpenTelemetry from every service (Spring Boot `spring-boot-starter-opentelemetry`, Python OTel
SDK) → OTLP → `grafana/otel-lgtm` (Grafana + Tempo + Loki + Prometheus). Provisioned dashboards:
service RED metrics, Kafka consumer lag, outbox backlog, DLQ size, LLM latency/tokens/cost-equivalent,
model score distribution. Structured JSON logs with trace ids. Actuator health/readiness probes.

### 6.10 Frontend

React 19 + Vite 8 + TypeScript, TanStack Router/Query/Table, Tailwind v4 + shadcn/ui,
React Flow (lineage DAG), MapLibre GL (supply-chain map), Recharts/ECharts, API client generated
from each service's OpenAPI spec. Role-based app shell for officer/supplier/auditor; a separate,
mobile-first public journey page for consumers. Live notifications via SSE. Testing: Vitest +
Testing Library, MSW for API mocks, Playwright E2E over the signature demo flow.
Visual direction is decided with the owner during the frontend phase (mockups first).

## 7. Testing strategy

| Level | Tooling | What it proves |
|---|---|---|
| Unit | JUnit 6, Mockito, AssertJ; pytest | Domain logic: hash chain, trace algorithms, rule evaluation, trust-score policy, feature engineering |
| Architecture | ArchUnit, Spring Modulith verify | Layering and module boundaries hold |
| Slice / integration | `@DataJpaTest`, `@WebMvcTest`, Testcontainers 2 (Postgres, Kafka, Keycloak, Redis) with `@ServiceConnection` | Real DB/Kafka behaviour: outbox, idempotent consumers, recursive CTEs, security rules |
| Contract | Pact (HTTP consumer/provider) + JSON-Schema checks for events | Services can't drift apart silently |
| AI evals | golden sets, Spring AI evaluators, promptfoo | Extraction accuracy, grounded answers, injection resistance |
| ML | pytest, data validation, metric thresholds | Training is reproducible and doesn't regress |
| E2E | Playwright against the Compose stack | The signature demo flow works end to end |
| Load / resilience | k6 (or Gatling) + fault injection (kill a service, pause Kafka) | Circuit breakers, retries, DLQ and outbox behave under failure; numbers in the README |

Coverage reported (JaCoCo, coverage.py) but not chased as a vanity number.

## 8. Running and deploying

- **Compose** (`docker compose up`): all services + Postgres, Kafka, Keycloak, Redis, MinIO,
  Mailpit, LGTM, frontend. Profiles: `core` (minimum to run the demo), `full` (+observability,
  Ollama). Healthcheck-gated startup, seed job, `make demo` prints URLs and demo logins.
- **Images**: multi-stage or Buildpacks/Jib, JRE-only, non-root, multi-arch; pushed to GHCR.
- **Kubernetes showcase**: kind cluster, Helm chart per service (umbrella chart), Gateway API with
  Envoy Gateway (ingress-nginx is retired), Strimzi for Kafka, CloudNativePG for Postgres,
  probes/resources/HPA/PDB/NetworkPolicies, Tilt for inner-loop dev, Argo CD as a stretch.
- **Public demo**: Cloudflare named tunnel to the gateway + frontend from the laptop (needs a
  cheap domain; quick tunnel as no-domain fallback). Static frontend can also go on Cloudflare
  Pages/Vercel pointing at the tunnel. A recorded demo video in the README covers offline times.
- **CI (GitHub Actions)**: per-service build + unit/integration tests (Testcontainers), frontend
  lint/test/build, Python tests, Pact verification, image build + push to GHCR on main,
  Playwright E2E on a Compose stack, nightly AI-eval job. Dependabot/Renovate.

## 9. Repository layout

Everything lives at the **repository root** — no wrapper project folder.

```
/services/{gateway,supplier,provenance,compliance,document-ai,notification}   Java (Gradle Kotlin DSL multi-project)
/services/risk-ml                                                              Python (uv)
/libs/{contracts,platform-starter}   shared event schemas; shared starter (security, OTel, problem details, outbox config)
/frontend                            React app
/deploy/{compose,helm,kind,keycloak,grafana}
/ml/{data-gen,notebooks,model-card.md}
/docs/{adr,architecture,api,demo-script.md}
/e2e                                 Playwright
```
Gradle over Maven: one multi-project build with shared convention plugins and build caching
(ADR). The old `ethical-sourcing-platform/` directory is removed on the rebuild branch.

## 10. Delivery phases

No time constraint (owner). Each phase ends runnable on **both** Compose and the kind cluster,
tested and documented. Kubernetes is **required**, not a stretch goal.

1. **Foundation**: repo skeleton, Gradle conventions, shared starter, Compose infra, Keycloak
   realm, gateway; kind cluster bootstrap script, umbrella Helm chart, Envoy Gateway (Gateway API),
   Strimzi, CloudNativePG; Tilt; shared config source (below); CI skeleton incl. chart checks;
   ADRs.
2. **Supplier + provenance core** (+ their screens): suppliers, sites, assets, N→M
   transformations, per-asset hash-chained ledger, trace back/forward, `@EthicalCheck`;
   outbox + Kafka.
3. **Compliance + notifications** (+ screens): rules, alerts, audits, the audit-failure saga, SSE.
4. **Frontend platform**: app shell and design system polish, lineage graph, map, public journey
   page (screens for each service already exist from phases 2–3).
5. **ML** (+ screens): data generator, risk model + SHAP, anomaly detection, MLflow, integration.
6. **AI** (+ screens): certificate extraction, risk narrative, assistant with tools + RAG, MCP,
   evals.
7. **Hardening**: Pact, E2E, load + fault tests on Compose and kind, dashboards, security pass.
8. **Production polish + public demo**: HPA/PDB/NetworkPolicies tuning, Argo CD GitOps,
   Cloudflare tunnel, demo video, final README and architecture docs.

**Keeping Compose and Kubernetes in step** (because K8s is required from phase 1):
- One source of truth for service config: each service's `application.yml` reads only env vars
  with defaults; a single `deploy/config/<service>.env` set feeds both Compose (`env_file`) and
  Helm (values → ConfigMap/Secret). Ports, probes (`/actuator/health/liveness|readiness`) and
  resource limits follow one convention across services.
- CI on every PR: `helm lint`, schema validation (kubeconform), and a kind smoke job that installs
  the umbrella chart and runs a health/smoke check. Full E2E on kind runs nightly; full E2E on
  Compose runs per PR.

## 10a. Clarifications (builder-check answers; all are design calls the owner can override)

- **Frontend is built per slice, not as one phase.** Each backend phase ships its own screens;
  phase 4 becomes the app shell, design system, lineage graph, map and public journey page.
  Screens for ML/AI land with phases 5/6. No stubbed throwaway screens.
- **`@EthicalCheck` uses one synchronous call.** provenance calls supplier
  `GET /suppliers/{id}/eligibility?material=…` returning ban status + valid certificate for that
  material. Chosen over a local projection: a ledger write must not succeed on stale compliance
  data; the cost (latency, a failure mode) is handled by a timeout + circuit breaker that **fails
  closed** (write rejected with 503, retryable). ADR records the trade-off.
- **Quantities and mass balance.** Every asset has `quantity` + `unit` (UCUM-style codes, e.g.
  `kg`, `m`, `pcs`). Each transformation type declares an expected yield range per input→output
  unit pair (e.g. cotton→yarn 0.85–0.95 kg/kg; fabric→garment 1.2–1.8 m/pcs) in a reference table.
  The ledger **records facts and accepts the event**; `compliance` raises a `RuleViolated` when
  outputs exceed inputs × max yield; the ML anomaly model uses the yield deviation as a feature.
- **Hash chain is per asset lineage.** Each ledger event stores `prevHash` = hash of the previous
  event for the same asset (inputs' head hashes for transformations, so the chain follows the DAG).
  Writes to different assets don't serialise; same-asset writes are serialised by a row lock on
  the asset head. "Verify" for a product = recompute the chain over its trace-back subgraph.
- **ML data flow.** Training uses the synthetic generator offline (`make train`), registered in
  MLflow. Live scoring uses features `risk-ml` builds from Kafka events. The demo seed job drives
  the **public APIs** (so events flow through Kafka like real traffic) with a fixed random seed;
  the scenario is designed so the failed audit moves the risk band from LOW to HIGH. E2E asserts
  the band change, not an exact score.
- **Identity mapping.** Keycloak user attribute `supplier_id` is mapped into the JWT as a claim;
  services check ownership against it. Auditors are assigned per audit by Keycloak user id in
  `compliance`. Officers see everything; roles are realm roles.
- **LLM in tests.** CI and E2E run against recorded LLM responses (WireMock stub of the
  OpenAI-compatible/Gemini endpoints). Live providers are used for the demo and the nightly eval
  job. Ollama is the offline fallback, not required.
- **Repo start and branching.** A long-lived `rebuild` branch (cut from `main`) is the
  integration branch for the new platform; each phase/feature is a short-lived branch off
  `rebuild` (e.g. `feat/phase-1-foundation`) merged back by the owner. The old
  `ethical-sourcing-platform/` directory is deleted in the first commit of phase 1 and all new
  code sits at the repo root; `BLUEPRINT.MD`/`IMPLEMENTATION-GUIDE.MD`
  move to `docs/history/`.

## 11. Decided vs left to the builder

**Decided with the owner**: microservices kept; local-first with Compose + Kubernetes
(approach 3), Kubernetes **required** and kept in step from phase 1; no time constraint; portfolio/interview purpose; backend depth first, AI/ML second; a Python ML service
the owner trains (not only LLM API calls); free-tier LLMs.

**Calls made in this design (owner to check)**: service split in §6.1; Kafka + outbox;
`@HttpExchange` over Feign; no Eureka/Config Server; Postgres + recursive CTEs over Neo4j;
Keycloak over Spring Authorization Server; Gradle over Maven; Gemini primary / Groq fallback;
REST (not gRPC) to the Python service; hash chain instead of blockchain; JSON Schema not Avro;
rebuild in this repo at the root, on a `rebuild` integration branch.

**Left to the builder**: exact patch versions (verify on release pages before pinning — research
dated 2026-12-12: Java 25, Spring Boot 4.2.x, Spring Cloud 2026.0.x, Spring AI 2.0.x,
Kafka 4.4, Keycloak 26.8, Postgres 18, Testcontainers 2.0, Gradle 9.9, React 19.2, Vite 8);
Resilience4j vs Framework 7 resilience annotations; package structure inside services; UI visual
direction (with owner); k6 vs Gatling.
