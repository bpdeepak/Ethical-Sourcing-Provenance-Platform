# Ethical Sourcing & Provenance Platform

A microservices platform that traces a product from raw material to finished good and keeps the
chain ethical: supplier trust scores, certificates, audits and compliance rules, with a public
consumer view of a product's journey. It is a portfolio project built on Java 25, Spring Boot 4.2,
Spring Cloud Gateway, Keycloak, PostgreSQL 18 and Kafka, with planned Python ML and LLM features.
It runs on Docker Compose for quick local use and on a kind (Kubernetes) cluster as a
production-like showcase. The full design is in
[the design spec](docs/superpowers/specs/2026-12-12-provenance-platform-rebuild-design.md).

## Status: phase 3c of 8 (supplier domain, provenance ledger, lineage, compliance, notifications and their screens)

Most of the domain is not built yet. This is what exists today:

- Login through Keycloak (realm `esp`, three demo roles, JWT bearer tokens).
- An API gateway (Spring Cloud Gateway Server WebMVC) with JWT validation, Redis-backed rate
  limiting, CORS and request ids.
- A supplier service: onboarding and approval, sites, certificates with verification and expiry, a trust
  score that moves only through events, and an eligibility check for the future provenance service.
  Every state change is published to Kafka topic `supplier.events.v1` through a transactional outbox, with
  versioned JSON Schema contracts in `libs/contracts`.
- A provenance service: assets (`/api/provenance/assets`), shipments, receipts and transformations (cotton to
  yarn to fabric to garment), each write appended to a hash-chained, append-only ledger. `trace` walks the
  lineage back or forward, `verify` re-checks the hashes. Every write first asks the supplier service
  whether the supplier is eligible, and fails closed (503) if it cannot be reached. Events go to
  `provenance.events.v1` through the outbox.
- A compliance service (`/api/compliance`): a rule catalogue, alerts, audits with
  findings, and an auditor list read from Keycloak. It consumes supplier and provenance events and publishes
  to `compliance.events.v1`; supplier consumes that and moves the trust score. See
  [The audit-failure chain](#the-audit-failure-chain).
- A notification service: an inbox, a live stream, email through Mailpit, and an append-only log of
  officer, auditor and supplier decisions. See [Notifications and the action log](#notifications-and-the-action-log).
- Two ways to run it: Docker Compose, and a kind cluster with Helm, Envoy Gateway (Gateway API),
  Strimzi and CloudNativePG. Tilt gives a fast inner loop on kind.
- A React app (`frontend/`) with role-based screens: officers manage suppliers, certificates and assets, check
  chains, work alerts, set rules, schedule audits and read the action log; suppliers keep their profile, record
  harvests and transformations, ship, receive and follow their audits; auditors run audits. All three get
  notifications live. See [Screens](#screens).
- Thirty-one ADRs ([index](docs/adr/README.md)) and GitHub Actions workflows for build, tests,
  a Compose smoke test, chart checks and a kind smoke test.

Not used yet: MinIO (off by default) and two of the six service databases; no service talks to them.
Document-AI and risk-ML services, and all ML and LLM features are planned for later phases.

The CI workflow files are committed but have not run on GitHub yet, so there are no badges and
no claim that they pass. Verified locally on Linux x86_64: `./gradlew check`, the Compose stack with `smoke.sh`
(through a scratch env file, not `make up`), `make chart-check`, and `make kind-deploy` with `make kind-smoke`.
Not verified in this round: `make up-full`, `make dev` (Tilt), and anything on macOS. The frontend on kind
(Envoy splitting `/` and `/api`) was checked by rendering the chart only: the kind smoke could not run on the
development machine in phase 2c because the host's inotify limit crashed kube-proxy. The compliance and
notification services and the chain have been run on Compose, not on kind.

## The audit-failure chain

An auditor fails an audit, and the platform reacts through events, with no orchestrator
([ADR 0025](docs/adr/0025-audit-failure-choreography.md)):

```
auditor closes audit FAILED --AuditClosed--> supplier: trust drops; below 40 the supplier is banned
supplier --TrustScoreChanged, SupplierBanned--> compliance: rules run
compliance --RuleViolated, AlertRaised--> officer (GET /api/compliance/alerts)
```

### In the app

Run `make up` and `make seed`, then open http://localhost:8090. Sign in as `officer@demo.esp` in one window and
as `auditor@demo.esp` in a private window or another browser profile ([Demo logins](#demo-logins)). This uses a
new supplier, so the demo suppliers stay as they are.

1. Officer: in **Suppliers**, choose **Register supplier**, open the new supplier and choose **Approve**.
2. Officer: on its page choose **Schedule audit** (standard `LABOUR`, any scope, auditor Alex Auditor, a due
   date). In the first seconds compliance may not know the supplier yet; if it refuses, submit again.
3. The auditor's window says "Audit assigned to you" without a reload.
4. Officer: on the supplier's page open **Alerts for this supplier**. The list is empty; leave it open.
5. Auditor: open the audit, **Start audit**, add a **Critical** and a **Major** finding. **Passed** can no longer
   be chosen. Choose **Failed**, write a summary, **Close audit**, then **Close as failed**.
6. The officer's list shows that the trust score fell below 50 and that the supplier was banned, without a reload.
7. Officer: open the ban alert, **Acknowledge** it, write a note and **Resolve** it. Its history names who did
   what, and the supplier's page shows the ban.

### Through the API

`make seed` schedules a labour audit of `SUP-002` assigned to `auditor@demo.esp`, so the demo starts from an
open audit. The auditor then, under `/api/compliance`:

1. finds it with `GET /audits` and starts it with `POST /audits/{id}/start`;
2. records findings with `POST /audits/{id}/findings` (`category`, `severity`, `description`);
3. closes it with `POST /audits/{id}/close` (`outcome`, `summary`). A `CRITICAL` finding forces `FAILED`.

A failed audit with one critical and one major finding costs 35 points, taking a supplier at 70 to 35, below
the ban threshold. The officer reads the result with `GET /alerts`. `make smoke` runs the whole chain on a
throwaway supplier, so the demo suppliers are not touched. Deltas are in
[ADR 0014](docs/adr/0014-trust-score-event-driven.md), rules in
[ADR 0023](docs/adr/0023-compliance-rule-catalogue.md).

## Notifications and the action log

Officers hear about new alerts, auditors about audits assigned to them, and suppliers about their own audits,
bans and expiring certificates ([ADR 0027](docs/adr/0027-notification-audiences-and-inbox.md)). In the app this
is the bell in the top bar and the officers' **Action log**. Every endpoint needs a token, and the inbox shows
only what is addressed to you.

| Endpoint | What it does |
| --- | --- |
| `GET /api/notifications?unread=&page=&size=` | your inbox, newest first (size 20, at most 100) |
| `GET /api/notifications/unread-count` | unread count |
| `POST /api/notifications/{id}/read` | mark one read; 404 if it is not yours |
| `POST /api/notifications/read-all` with `{"before": "<instant>"}` | mark everything up to that time read |
| `GET`, `PUT /api/notifications/preferences` | `emailEnabled`, and for officers `minSeverity` (for alert emails) |
| `GET /api/notifications/stream` | live updates over SSE ([ADR 0028](docs/adr/0028-live-updates-over-sse.md)) |
| `GET /api/actions?actorId=&action=&subjectType=&subjectId=` | officers only: the action log ([ADR 0029](docs/adr/0029-audited-action-log.md)), with actors' names ([ADR 0031](docs/adr/0031-names-resolved-on-read.md)) |

```bash
OFFICER=$(make -s token TOKEN_USER=officer@demo.esp)
curl -N -H "Authorization: Bearer $OFFICER" http://localhost:8080/api/notifications/stream
```

Email goes to Mailpit (http://localhost:8025 on Compose), for events less than an hour old.

## Screens

Every role signs in through Keycloak and lands on its own screens.

| Role | Screens |
| --- | --- |
| Officer | Suppliers (with links to the batches a supplier made, its alerts and audits, **Schedule audit** and its history), Assets, Alerts, Audits, Rules, Action log |
| Auditor | My audits (the landing page: start, record findings, close), Suppliers (read only) |
| Supplier | My assets, Record harvest, Record transformation, My profile, My certificates, My audits (findings once closed) |

All three have **Notifications** behind the bell, with email settings. A short message appears when something
arrives. The inbox, the unread count, the alerts list, audits, suppliers and a supplier's own profile then refresh by
themselves; other pages show new data when you open or return to them
([ADR 0030](docs/adr/0030-one-live-stream-per-browser.md)).

An alert about a banned supplier, as an officer sees it:

![Alert for a banned supplier, light theme](docs/assets/3c-alert-light.png)
![Alert for a banned supplier, dark theme](docs/assets/3c-alert-dark.png)

The asset page shows the trace back to the
raw material as a place-led list, each transformation as a card (inputs, site, outputs with quantities), and a
chain check that re-verifies the ledger when you open it. Light and dark follow the OS, with a toggle.

![Asset detail, light theme](docs/assets/2c-asset-light.png)
![Asset detail, dark theme](docs/assets/2c-asset-dark.png)

Run the frontend after `make up` and `make seed`:

- **Compose:** http://localhost:8090 (`FRONTEND_HOST_PORT` to change). nginx serves the app and proxies `/api`.
- **Dev:** `make frontend-dev` starts Vite on http://localhost:5173; `/api` proxies to the gateway on `localhost:18080`, so start Compose with `GATEWAY_HOST_PORT=18080` (edit `frontend/vite.config.ts` to change it).
- **kind:** the app is on the same host as the API (see [Kubernetes](#kubernetes-kind)).

Sign in with a demo user from [Demo logins](#demo-logins). More in [`frontend/README.md`](frontend/README.md).

Known limits:

- Affected goods are found batch by batch; there is no single view of everything downstream of a supplier yet.
- A form that is already open is not updated live. Saving over someone else's change shows a conflict with a
  reload.
- An officer can dismiss an open alert without having seen its newest violation: a violation that joins an open
  alert does not change the alert's version, so there is no conflict.
- One tab holds the live stream for all of them. When that tab is closed or reloaded, its slot (you have 5) stays
  taken for about 40 s, so several quick reloads can pause live updates for about 30 s.
- At phone width, pages scroll sideways.
- A supplier's History does not list certificate actions; they are in the Action log.
- Yield violations recorded before phase 3c have no material total, so their alerts state no excess.
- Yield reference values have an API but no screen.

## Quick start (Docker Compose)

You need Docker with Compose v2, `make`, `curl`, `python3` and `jq` (`jq` is used by `make seed` and `make smoke`). No JDK: the images build inside
Docker.

```bash
make up      # copies .env.example to .env on first run, builds images, starts the stack
make smoke   # end-to-end checks against the gateway, including events on Kafka; prints "smoke passed"
make down    # stops the stack AND deletes its volumes (databases, MinIO data)
```

The first `make up` takes a few minutes. `make seed` creates the demo suppliers `SUP-001` to `SUP-004` (approved, each with a site and a verified certificate) and builds the chain cotton to yarn to fabric to garment across them;
it is idempotent (fixed request ids, so a second run is a set of replays) and `make smoke` runs it too. Other targets: `make logs`, `make up-full` (adds
Grafana, OpenTelemetry export and MinIO), `make token TOKEN_USER=officer@demo.esp` (prints an access
token).

The Keycloak admin console (http://localhost:8180) and the MinIO console (`make up-full` only) log in with the values you
set in `.env`: `KEYCLOAK_ADMIN_USER` (default `admin`) and `KEYCLOAK_ADMIN_PASSWORD`, and `MINIO_ROOT_USER`
and `MINIO_ROOT_PASSWORD`. On kind the Keycloak admin user is `admin` with the same
`KEYCLOAK_ADMIN_PASSWORD`.

Try it by hand:

```bash
TOKEN=$(make -s token TOKEN_USER=supplier.cotton@demo.esp)
curl -H "Authorization: Bearer $TOKEN" http://localhost:8080/api/suppliers/me

make seed
curl -H "Authorization: Bearer $TOKEN" "http://localhost:8080/api/suppliers/SUP-001/eligibility?material=COTTON"
```

Trace and verify the seeded garment (use your `GATEWAY_HOST_PORT` if you changed it from 8080):

```bash
OFFICER=$(make -s token TOKEN_USER=officer@demo.esp)
GARMENT=$(curl -s -H "Authorization: Bearer $OFFICER" "http://localhost:8080/api/provenance/assets?material=GARMENT" | jq -r '.content[0].id')
curl -s -H "Authorization: Bearer $OFFICER" "http://localhost:8080/api/provenance/assets/$GARMENT/trace?direction=back" | jq .
curl -s -H "Authorization: Bearer $OFFICER" "http://localhost:8080/api/provenance/assets/$GARMENT/verify" | jq .
```

The OpenAPI documents are at http://localhost:8080/api/suppliers/v3/api-docs, and likewise under `/api/provenance`,
`/api/compliance` and `/api/notifications` (through the gateway they still need a bearer token).

Behaviours worth knowing:

- The app keeps tokens in memory only, so a reload signs in again. Keycloak's session answers silently, so you
  usually see a brief redirect and no login form ([ADR 0020](docs/adr/0020-browser-auth-pkce-in-memory.md)).
- Each write form creates one `requestId` when it opens and reuses it on retry, so a double click or a retry
  after a timeout is one ledger event.
- Provenance writes need a client `requestId` (UUID). Repeating one returns the asset's current state, not
  its state at the time of the original event (with holder and consignee hidden once you no longer have custody),
  and does not call the supplier service again.
- Visibility: officers see everything, suppliers see assets they hold, held or are consigned, and only
  officers can trace forward. An asset you cannot see is a 404. A supplier's asset list includes shipments
  consigned to them.
- Eligibility answers `eligible` plus reason codes `SUPPLIER_BANNED`, `SUPPLIER_NOT_APPROVED` and
  `NO_VALID_CERTIFICATE_FOR_MATERIAL`.
- A certificate number is unique only among live claims (`PENDING_VERIFICATION`, `VERIFIED`), so rejecting a
  squatter frees the number.
- Two concurrent edits to one supplier: the loser gets 409 `concurrent-modification`.
- `frontend/openapi/*.json` are committed API snapshots and the tests fail when they drift; refresh them with
  `./gradlew :services:supplier:test --tests '*SupplierApiIT' :services:compliance:test --tests '*OpenApiSnapshotIT' :services:provenance:test --tests '*OpenApiSnapshotIT' :services:notification:test --tests '*OpenApiSnapshotIT' -Desp.openapi.update=true`.

### Upgrading from phase 2a

Add `PROVENANCE_CLIENT_SECRET` to your `.env` (see `.env.example`); Compose refuses to start without it.
Keycloak imports the realm only once, so an existing Keycloak must be re-created (`make down`, which deletes all data, or a fresh
pod on kind) to get the `esp-provenance` client and the new demo suppliers.

### Upgrading from phase 2c

- Add `COMPLIANCE_CLIENT_SECRET` to your `.env`, and `COMPLIANCE_DB_PASSWORD` if it is absent (see
  `.env.example`); Compose refuses to start without them.
- Keycloak imports the realm only once, so an existing Keycloak must be re-created to get the
  `esp-compliance` client.
- On a stack kept from `main`, compliance evaluates the retained event history on its first start, so old
  transforms above the yield limit can cost suppliers trust.
- A database that ran an earlier version of the compliance migrations from the phase 3a branch must be reset.

On Compose, `make down` then `make up` avoids the last three (it deletes all data).

### Upgrading from phase 3a

- Add `NOTIFICATION_CLIENT_SECRET` to your `.env`, and `NOTIFICATION_DB_PASSWORD` if it is absent (see
  `.env.example`); Compose refuses to start without them.
- Run `make up` (or `make kind-deploy` on kind) on the existing stack. Nothing has to be removed first: the new
  secret and realm re-create Keycloak, which imports the `esp-notification` client, and the databases are kept.
  Keycloak has no volume, so users you added by hand are lost.
- **Do not run `make down` to upgrade: it deletes all data.** On Compose, `docker compose down` keeps the
  databases but loses the Kafka event history, which has no volume either.
- On first start the inbox fills from the retained event history, with no email for events older than an hour.
  The action log has nothing from before the upgrade.

### Re-queue failed emails

An email that fails 8 times, for example in a long mail outage or while Keycloak lacks the `esp-notification`
client, is marked `FAILED` and not tried again. Fix the cause, then queue those emails again (Compose):

```bash
docker compose exec postgres psql -U postgres -d notification -c \
  "UPDATE email_job SET status = 'PENDING', attempts = 0, next_attempt_at = now() WHERE status = 'FAILED'"
```

Recipients who already got the email are skipped.

### Optional settings

With defaults: `ESP_EVENTS_ATTEMPTS` (4), `ESP_EVENTS_BACKOFF_INITIAL` (1s) and
`ESP_EVENTS_BACKOFF_MULTIPLIER` (4) for event retries
([ADR 0024](docs/adr/0024-consuming-events.md)), and `ESP_EXPIRY_SCAN_CRON` (daily at 06:00 UTC) for the
certificate expiry scan. For notification: `ESP_EMAIL_MAX_AGE` (1h), `ESP_MAIL_FROM` (`no-reply@demo.esp`),
`SPRING_MAIL_HOST` (`mailpit`), `SPRING_MAIL_PORT` (1025), `ESP_STREAM_HEARTBEAT` (15s) and
`ESP_STREAM_MAX_PER_USER` (5); the rest are in its
[`application.yml`](services/notification/src/main/resources/application.yml). Set them in the service's file
under `deploy/config/` (`notification.env` for these), which wins over `common.env`.

### Demo logins

These users are intentional demo data in the committed Keycloak realm
([`deploy/keycloak/realm-esp.json`](deploy/keycloak/realm-esp.json)). All use the password
`demo1234`. Never reuse this realm in production.

| User | Role | Notes |
| --- | --- | --- |
| `officer@demo.esp` | `officer` | no supplier id |
| `supplier.cotton@demo.esp` | `supplier` | `supplier_id` claim `SUP-001` |
| `supplier.spinning@demo.esp`, `supplier.weaving@demo.esp`, `supplier.garment@demo.esp` | `supplier` | `supplier_id` claim `SUP-002`, `SUP-003`, `SUP-004` |
| `auditor@demo.esp` | `auditor` | no supplier id |

The `esp-dev` client used by `make token` allows the password grant for dev and smoke tests only.
Details: [`deploy/keycloak/README.md`](deploy/keycloak/README.md).

### URLs and ports (Compose)

All ports bind to `127.0.0.1`.

| What | URL / address | Override in `.env` |
| --- | --- | --- |
| Gateway (API) | http://localhost:8080 | `GATEWAY_HOST_PORT` |
| Keycloak | http://localhost:8180 | `KEYCLOAK_HOST_PORT` (see note below) |
| Mailpit UI | http://localhost:8025 | `MAILPIT_HOST_PORT` |
| MinIO console (`make up-full` only) | http://localhost:9001 | `MINIO_CONSOLE_HOST_PORT` |
| Grafana (`make up-full` only) | http://localhost:3000 | `GRAFANA_HOST_PORT` |
| PostgreSQL | `localhost:5432` | `POSTGRES_HOST_PORT` |
| Kafka (from the host) | `localhost:29092` | `KAFKA_HOST_PORT` |
| Redis | `localhost:6379` | `REDIS_HOST_PORT` |

Things a new user may trip over:

- **Port already in use.** Set the variable from the table in `.env` (for example
  `GATEWAY_HOST_PORT=18080`). `make smoke` reads the same variables from your shell, so run
  `GATEWAY_HOST_PORT=18080 make smoke`.
- **Changing `KEYCLOAK_HOST_PORT`** also needs `ESP_SECURITY_ISSUER` in
  [`deploy/config/env/compose.env`](deploy/config/env/compose.env) changed to match. Tokens carry
  the public URL as issuer, and the services check it.
- **`make down` deletes volumes**, so all database and MinIO data is lost. Use
  `docker compose down` to keep it.
- **Memory:** `docker stats` showed about 2.9 GB across the Compose core containers after startup and 3.2 GB after
  the browser tests (Keycloak about 650 MB, each Java service 280 to 410 MB). Grafana and MinIO (`make up-full`) add more.
- **Restarting only Keycloak** gives it new signing keys, so services get 401 from each other until their cached
  tokens expire. Restart the whole stack instead.

## Kubernetes (kind)

Needs Docker and `make tools`, which downloads pinned, checksum-verified `kind`, `kubectl`,
`helm`, `tilt` and `kubeconform` into `.tools/bin` (nothing is installed globally).
`scripts/tools.sh` supports Linux x86_64 and macOS arm64; the macOS path is untested.

```bash
make tools
make kind-up       # creates cluster "esp", installs Envoy Gateway, Strimzi, CloudNativePG
make kind-deploy   # builds images, loads them into kind, installs the Helm chart (needs .env)
make kind-smoke    # the same checks, through Envoy Gateway
make kind-down     # deletes the cluster
```

`KIND_FULL=1 make kind-deploy` (or `KIND_FULL=1 make dev`) adds Grafana, OpenTelemetry export and MinIO.

`make kind-deploy` reads secrets from `.env` (`cp .env.example .env` if you have not run
`make up`). Entry points: API at http://esp.localhost:8088, Keycloak at
http://auth.esp.localhost:8088. Same demo logins. `*.localhost` names resolve to loopback in most browsers and on many systems; if `curl` or your
OS does not resolve them, add `127.0.0.1 esp.localhost auth.esp.localhost` to `/etc/hosts`. Measured memory of the
whole cluster: about 5.5 GiB, without Grafana and MinIO.

Inner loop with [Tilt](https://tilt.dev):

```bash
make dev     # tilt up, pinned to context kind-esp; needs make kind-up first
```

- `tilt down` uninstalls the whole `esp` release, databases included. Run `make kind-deploy`
  again afterwards.
- A low host `fs.inotify.max_user_instances` can make Tilt show no logs for some pods. Builds
  and file watching still work. Raising the sysctl fixes it.

`make chart-check` runs the offline `helm lint` and `kubeconform` gate that CI also uses.

## Tests

```bash
make test    # ./gradlew check; needs Docker (Testcontainers) and a JDK 17 or newer to start Gradle
```

The build uses JDK 25 and downloads it to `~/.gradle/jdks` if the machine has none.

On a 16 GB machine, including WSL2, stop the Compose stack before the backend tests or kind.

Frontend tests: `cd frontend && npm run lint && npm test` (see [`frontend/README.md`](frontend/README.md)).


## Repository layout

| Path | Contents |
| --- | --- |
| `services/gateway`, `services/supplier`, `services/provenance`, `services/compliance`, `services/notification` | The five Spring Boot services |
| `frontend/` | React app, committed OpenAPI snapshots and Playwright tests |
| `libs/platform-starter` | Shared starter: JWT security, Problem Details errors, defaults |
| `build-logic/` | Gradle convention plugins (see ADR 0002) |
| `deploy/compose/` | Compose files for infrastructure and services (`compose.yaml` includes them) |
| `deploy/config/` | Env files shared by Compose and Helm (ADR 0004) |
| `deploy/helm/` | `esp` umbrella chart and reusable `service` chart |
| `deploy/kind/` | kind cluster config and operator values |
| `deploy/keycloak/` | Realm export and notes |
| `scripts/` | Smoke test, token helper, kind and tool scripts |
| `docs/architecture/` | [Architecture overview](docs/architecture/overview.md) |
| `docs/adr/` | Architecture decision records ([index](docs/adr/README.md)) |
| `docs/superpowers/` | Design spec and implementation plan |
| `docs/history/` | Original 2025 project brief, kept for reference |

## Documentation

- [Architecture overview](docs/architecture/overview.md): what runs today, and the target design.
- [Design spec](docs/superpowers/specs/2026-12-12-provenance-platform-rebuild-design.md): the
  eight phases and the reasoning behind them.
- [ADR index](docs/adr/README.md).

## License

MIT, see [LICENSE](LICENSE).
