# Phase 1 — Foundation Implementation Plan

**Goal:** A walking skeleton of the new platform: a user logs in with Keycloak, calls the gateway,
and reaches a minimal `supplier-service` that knows who they are — running identically on
Docker Compose and on a local kind cluster, with CI proving both.

**Architecture:** Gradle multi-project at the repo root (`build-logic` convention plugins,
`libs/platform-starter` shared Spring Boot starter, `services/*`). Infrastructure via Compose
(`compose.yaml` at root) and via an umbrella Helm chart on kind with Envoy Gateway (Gateway API),
Strimzi and CloudNativePG. Both read one set of env files in `deploy/config/`. Services use the
same logical hostnames (`postgres`, `kafka`, `keycloak`, `redis`, `minio`, `mailpit`, `otel-lgtm`)
in both environments; on kind these are Service aliases.

**Tech Stack:** Java 25, Spring Boot 4.2.x, Spring Cloud 2026.0.x (Gateway server-webmvc),
Spring Security OAuth2 resource server, Gradle 9.9 (Kotlin DSL), Testcontainers 2, JUnit 6,
WireMock, Keycloak 26.8, PostgreSQL 18, Kafka 4.4 (KRaft), Redis, MinIO, Mailpit,
grafana/otel-lgtm, kind, Helm, Envoy Gateway, Strimzi, CloudNativePG, Tilt, GitHub Actions.

**Spec:** `docs/superpowers/specs/2026-12-12-provenance-platform-rebuild-design.md`
(phase 1 = §10 item 1; also §6.5, §8, §9, §10a).

## Global Constraints

- All code at the repo root; no `ethical-sourcing-platform/` folder (spec §9).
- Work on branch `feat/phase-1-foundation` cut from `rebuild`; the owner merges it into `rebuild`.
- Commit messages: conventional commits, imperative, subject ≤ 72 chars, author is the repo owner.
- Versions: verify each on Maven Central / the project's release page before pinning, using the
  newest GA patch of: Java 25, Spring Boot 4.2, Spring Cloud 2026.0, Gradle 9.9, Testcontainers
  2.0, Keycloak 26.8, PostgreSQL 18, Kafka 4.4. Record them only in `gradle/libs.versions.toml`,
  `scripts/tools.versions` and image tags in `compose.yaml`/Helm values. If a newer minor breaks
  the build, drop to the previous minor and note it in the ADR.
- Use context7 docs for Spring Cloud Gateway server-webmvc, Spring Security, Boot 4 property
  names before writing config — several changed in Boot 4.
- No `ddl-auto`; Flyway owns schema. No secrets committed: real values in `.env` (gitignored),
  `.env.example` committed. Demo user passwords in the Keycloak realm file are intentional demo
  data and documented as such.
- Don't install anything globally. CLI tools (kind, kubectl, helm, tilt, kubeconform) go to
  `.tools/bin` via `scripts/tools.sh`.
- Base Java package `com.ethicalsource`; Gradle group `com.ethicalsource`.
- Every service listens on container port `8080`; health at `/actuator/health/{liveness,readiness}`.
- Host ports (Compose): gateway `8080`, Keycloak `8180`, Grafana `3000`, Mailpit `8025`,
  MinIO console `9001`, Postgres `5432`, Kafka `29092`, Redis `6379` — each overridable via `.env`.
- kind public entry: `http://esp.localhost:8088` (API) and `http://auth.esp.localhost:8088`
  (Keycloak), via Envoy Gateway NodePort `30080` mapped to host `8088`.
- Code comments: one line, explain why. Each significant decision gets an ADR in `docs/adr/`.

## Review Focus

1. **Keycloak issuer mismatch** — the browser reaches Keycloak at a public URL, services fetch
   keys from `http://keycloak:8080`. Expected: tokens validate (issuer checked against the
   public URL, keys from the internal URL). Pinned in Task 5 `KeycloakTokenIT`.
2. **Fresh clone, cold start** — services must not crash-loop while Postgres/Keycloak/Kafka boot.
   Expected: `make up` reaches healthy without retries by hand. Pinned in Task 7 smoke + CI job.
3. **Officer/auditor tokens have no `supplier_id`** — expected `supplierId: null`, never a 500.
   Pinned in Task 2 converter test and Task 5 `MeControllerTest`.
4. **Bad tokens** (expired, wrong issuer, wrong audience, garbage) — expected 401 with
   `application/problem+json`, never 500 or an HTML page. Pinned in Task 2 and Task 6.
5. **Anonymous traffic rate limiting** — unauthenticated requests must be keyed per client IP,
   not one shared bucket that lets one caller lock everyone out. Pinned in Task 6.

---

## File Structure

```
.gitignore .gitattributes .editorconfig .env.example Makefile README.md LICENSE
compose.yaml                                  root entry; `include:`s deploy/compose/*.yaml
settings.gradle.kts  gradle/libs.versions.toml  gradlew gradlew.bat gradle/wrapper/*
build-logic/                                  included build with convention plugins
  settings.gradle.kts build.gradle.kts
  src/main/kotlin/esp.java-conventions.gradle.kts         toolchain 25, JUnit platform, test logging, JaCoCo
  src/main/kotlin/esp.spring-library-conventions.gradle.kts
  src/main/kotlin/esp.spring-service-conventions.gradle.kts  boot plugin, platform-starter dep, Testcontainers
libs/platform-starter/src/main/java/com/ethicalsource/platform/
  security/{Role,CurrentUser,KeycloakJwtAuthenticationConverter,PlatformJwtDecoders,
            PlatformSecurityProperties,CurrentUserArgumentResolver,ProblemAuthenticationEntryPoint,
            PlatformSecurityAutoConfiguration}.java
  web/{PlatformException,PlatformExceptionHandler,PlatformWebAutoConfiguration}.java
  config/PlatformDefaultsEnvironmentPostProcessor.java  + resources/esp-platform-defaults.properties
  resources/META-INF/spring/org.springframework.boot.autoconfigure.AutoConfiguration.imports
  resources/META-INF/spring.factories                  (EnvironmentPostProcessor registration — check Boot 4 location)
services/supplier/   SupplierApplication, me/MeController, me/MeResponse, application.yml, db/migration/
services/gateway/    GatewayApplication, RouteConfig, RateLimitConfig, RequestIdFilter, application.yml
deploy/config/{common,gateway,supplier}.env   deploy/config/env/{compose,kind}.env
deploy/compose/{infra,services}.yaml
deploy/postgres/init/01-databases.sh
deploy/keycloak/realm-esp.json
deploy/docker/java-service.Dockerfile
deploy/kind/cluster.yaml
deploy/helm/service/          generic per-service chart (Deployment, Service, ConfigMap, HTTPRoute)
deploy/helm/esp/              umbrella chart: infra templates + service aliases
scripts/{tools.sh,tools.versions,kind-up.sh,kind-deploy.sh,smoke.sh,get-token.sh}
Tiltfile
.github/workflows/{ci.yml,k8s.yml}
docs/adr/0000-template.md … docs/adr/0010-*.md   docs/history/{BLUEPRINT.MD,IMPLEMENTATION-GUIDE.MD}
```

---

### Task 1: Repo reset, Gradle skeleton and local tools

**Files:**
- Delete: `ethical-sourcing-platform/` (entire directory)
- Move: `BLUEPRINT.MD`, `IMPLEMENTATION-GUIDE.MD` → `docs/history/`
- Create: `.gitignore`, `.gitattributes`, `.editorconfig`, `settings.gradle.kts`,
  `gradle/libs.versions.toml`, `gradlew`, `gradlew.bat`, `gradle/wrapper/*`, `build-logic/**`,
  `scripts/tools.sh`, `scripts/tools.versions`, `Makefile`, `docs/adr/0000-template.md`,
  `docs/adr/0001-record-architecture-decisions.md`, `docs/adr/0002-gradle-multi-project.md`

**Interfaces:**
- Produces: convention plugin ids `esp.java-conventions`, `esp.spring-library-conventions`,
  `esp.spring-service-conventions`; version-catalog aliases used by later tasks:
  `libs.spring.boot.*`, `libs.spring.cloud.bom`, `libs.testcontainers.*`, `libs.wiremock`,
  `libs.testcontainers.keycloak`; Make targets `tools`, `test`.

- [ ] **Step 1:** `git switch rebuild && git switch -c feat/phase-1-foundation`; delete
  `ethical-sourcing-platform/`; `git mv` the two blueprint docs to `docs/history/`.
- [ ] **Step 2:** Generate the wrapper without a global Gradle:
  `docker run --rm -u $(id -u):$(id -g) -v "$PWD":/w -w /w gradle:9.9-jdk25 gradle wrapper --gradle-version <9.9.x>`
  (if that image tag doesn't exist, download the Gradle distribution zip into the scratchpad and
  run its `bin/gradle wrapper`).
- [ ] **Step 3:** Write `settings.gradle.kts` (`includeBuild("build-logic")`, includes
  `libs:platform-starter`, `services:supplier`, `services:gateway`), the version catalog, and the
  three convention plugins. `esp.java-conventions`: Java toolchain 25, `-parameters`,
  `useJUnitPlatform()`, JaCoCo report on `check`. `esp.spring-service-conventions` applies the Boot
  plugin, adds `implementation(project(":libs:platform-starter"))`, and test deps
  (spring-boot-starter-test, Testcontainers JUnit + Postgres, spring-security-test).
- [ ] **Step 4:** `scripts/tools.versions` pins kind, kubectl, helm, tilt, kubeconform;
  `scripts/tools.sh` downloads each (linux/amd64 and darwin/arm64) into `.tools/bin`, verifies
  checksums where the project publishes them, and is idempotent. `Makefile`: `tools`, `test`
  (`./gradlew check`), and `PATH := $(CURDIR)/.tools/bin:$(PATH)`.
- [ ] **Step 5:** Verify: `./gradlew help` succeeds; `make tools && .tools/bin/kind version && .tools/bin/helm version` print the pinned versions; running `make tools` twice downloads nothing the second time.
- [ ] **Step 6:** ADR 0001 (record decisions, MADR-lite template: Context / Decision /
  Alternatives / Consequences) and ADR 0002 (Gradle multi-project + convention plugins vs Maven
  multi-module: shared conventions, build cache, one command for the whole repo).
- [ ] **Step 7:** Commit `chore: reset repo to root layout with gradle build skeleton`.

---

### Task 2: platform-starter — security

**Files:**
- Create: `libs/platform-starter/build.gradle.kts` and the `security/` classes listed above
- Test: `libs/platform-starter/src/test/java/com/ethicalsource/platform/security/{KeycloakJwtAuthenticationConverterTest,PlatformJwtDecodersTest,PlatformSecurityAutoConfigurationTest}.java`

**Interfaces:**
- Produces:
  - `enum Role { OFFICER, SUPPLIER, AUDITOR }` with `static Optional<Role> fromClaim(String)` (case-insensitive; unknown → empty)
  - `record CurrentUser(String userId, Set<Role> roles, @Nullable String supplierId)` with `static CurrentUser from(Jwt jwt)` and `boolean has(Role role)`
  - `class KeycloakJwtAuthenticationConverter implements Converter<Jwt, AbstractAuthenticationToken>` — authorities `ROLE_<ROLE>` from `realm_access.roles`; principal name = `sub`
  - `@ConfigurationProperties("esp.security") record PlatformSecurityProperties(URI issuer, URI jwkSetUri, String audience /* default "esp-api" */, List<String> publicPaths)`
  - `final class PlatformJwtDecoders { static JwtDecoder create(PlatformSecurityProperties p) }` — keys from `jwkSetUri`, validators: timestamps + issuer equals `issuer` + `aud` contains `audience`
  - `CurrentUserArgumentResolver` so controllers can declare a `CurrentUser` parameter
  - `ProblemAuthenticationEntryPoint` — 401 as `application/problem+json`, `type` = `https://errors.ethicalsource.dev/unauthorized`
  - `PlatformSecurityAutoConfiguration` — `@ConditionalOnMissingBean(SecurityFilterChain.class)` stateless chain: CSRF off (bearer-only API), `/actuator/health/**`, `/actuator/info` and `publicPaths` permitted, everything else authenticated; JwtDecoder bean from `PlatformJwtDecoders`

- [ ] **Step 1: Write failing tests**

```java
// KeycloakJwtAuthenticationConverterTest
@Test void mapsKnownRealmRolesAndIgnoresOthers() {
  var jwt = jwt(Map.of("sub","u-1","realm_access",Map.of("roles",List.of("supplier","offline_access","default-roles-esp")),"supplier_id","SUP-001"));
  var auth = converter.convert(jwt);
  assertThat(auth.getAuthorities()).extracting(GrantedAuthority::getAuthority).containsExactly("ROLE_SUPPLIER");
  assertThat(auth.getName()).isEqualTo("u-1");
}
@Test void officerWithoutSupplierClaimHasNullSupplierId() {
  var user = CurrentUser.from(jwt(Map.of("sub","u-2","realm_access",Map.of("roles",List.of("officer")))));
  assertThat(user.supplierId()).isNull();
  assertThat(user.has(Role.OFFICER)).isTrue();
}
@Test void missingRealmAccessMeansNoRoles() { /* roles empty, no exception */ }

// PlatformJwtDecodersTest — sign tokens with a locally generated RSA key; serve its JWKS from WireMock as jwkSetUri
@Test void acceptsTokenWithExpectedIssuerAndAudience()
@Test void rejectsWrongIssuer()        // assertThatThrownBy(...).isInstanceOf(JwtValidationException.class)
@Test void rejectsMissingAudience()
@Test void rejectsExpiredToken()

// PlatformSecurityAutoConfigurationTest — minimal @SpringBootApplication with one @GetMapping("/probe") using CurrentUser
@Test void unauthenticatedRequestGets401ProblemJson()  // status 401, content type application/problem+json, $.type ends with "/unauthorized"
@Test void garbageBearerTokenGets401ProblemJson()
@Test void healthIsPublic()
@Test void currentUserIsInjected()                     // with(jwt().jwt(j -> j.claim("supplier_id","SUP-001"))) → body contains SUP-001
```

- [ ] **Step 2:** Run `./gradlew :libs:platform-starter:test` — expect compilation failure / FAIL.
- [ ] **Step 3:** Implement the classes above. Register the auto-configuration in
  `META-INF/spring/org.springframework.boot.autoconfigure.AutoConfiguration.imports`.
- [ ] **Step 4:** Run `./gradlew :libs:platform-starter:test` — expect PASS.
- [ ] **Step 5:** ADR 0003 "Keycloak as identity provider" (vs Spring Authorization Server:
  real-world IdP, admin UI, realm export; cost: one more heavy container) — include the
  split issuer/JWKS decision and why audience is checked.
- [ ] **Step 6:** Commit `feat(platform): add jwt security auto-configuration`.

---

### Task 3: platform-starter — errors and platform defaults

**Files:**
- Create: `web/{PlatformException,PlatformExceptionHandler,PlatformWebAutoConfiguration}.java`,
  `config/PlatformDefaultsEnvironmentPostProcessor.java`, `resources/esp-platform-defaults.properties`
- Test: `web/PlatformExceptionHandlerTest.java`, `config/PlatformDefaultsEnvironmentPostProcessorTest.java`

**Interfaces:**
- Produces:
  - `abstract class PlatformException extends RuntimeException` with `PlatformException(HttpStatus status, String errorType, String detail)`; `errorType` becomes `type` = `https://errors.ethicalsource.dev/<errorType>`
  - `PlatformExceptionHandler extends ResponseEntityExceptionHandler` (`@RestControllerAdvice`): maps `PlatformException` → its status; unhandled exceptions → 500 problem with generic detail (no stack/message leak); adds `traceId` (current span) and `instance` (request path) to every ProblemDetail
  - Defaults (lowest precedence, overridable by env): `server.shutdown=graceful`, liveness/readiness probes enabled, readiness group includes `db` when a DataSource exists, `management.tracing.sampling.probability=1.0`, OTLP traces/metrics/logs endpoint from `OTEL_EXPORTER_OTLP_ENDPOINT` default `http://otel-lgtm:4318`, export toggled by `ESP_OTEL_ENABLED` (default `true`), structured console logging (`ecs`), `spring.jpa.open-in-view=false`, `spring.jpa.hibernate.ddl-auto=none`
- Also: add `spring-boot-starter-opentelemetry`, `spring-boot-starter-actuator`, `spring-boot-starter-validation` as `api` dependencies of the starter.

- [ ] **Step 1: Write failing tests**

```java
@Test void platformExceptionBecomesProblemWithTypeAndTraceId()  // 409, type ".../supplier-banned", $.traceId exists, $.instance == "/probe"
@Test void unexpectedExceptionIsGeneric500WithoutMessageLeak()  // detail doesn't contain the exception message
@Test void validationErrorListsFieldErrors()                     // 400, $.errors[0].field == "name"
@Test void defaultsAreAppliedWhenNotSet()                        // env has management.tracing.sampling.probability = 1.0
@Test void explicitPropertyOverridesDefault()                    // set server.shutdown=immediate → stays immediate
```

- [ ] **Step 2:** Run `./gradlew :libs:platform-starter:test` — expect FAIL.
- [ ] **Step 3:** Implement. Check (context7) where Boot 4 registers `EnvironmentPostProcessor`
  and the exact OTLP/structured-logging property names.
- [ ] **Step 4:** Run tests — expect PASS.
- [ ] **Step 5:** Commit `feat(platform): add problem details and platform defaults`.

---

### Task 4: Shared config, Keycloak realm and Compose infrastructure

**Files:**
- Create: `compose.yaml`, `deploy/compose/compose.infra.yaml`, `deploy/postgres/init/01-databases.sh`,
  `deploy/keycloak/realm-esp.json`, `deploy/config/common.env`, `deploy/config/env/compose.env`,
  `deploy/config/env/kind.env`, `.env.example`, `scripts/get-token.sh`,
  `docs/adr/0004-one-config-source-for-compose-and-kubernetes.md`,
  `docs/adr/0005-database-per-service-on-shared-instance.md`
- Modify: `Makefile` (targets `infra-up`, `down`, `token`)

**Interfaces:**
- Produces:
  - Realm `esp`; realm roles `officer`, `supplier`, `auditor`.
  - Clients: `esp-spa` (public, standard flow + PKCE S256, redirect `http://localhost:5173/*` and `http://esp.localhost:8088/*`); `esp-dev` (public, **direct access grants on**, dev/smoke only — documented as such).
  - Mappers on both clients: user attribute `supplier_id` → claim `supplier_id`; audience `esp-api`.
  - Users (password `demo1234`, documented as demo data): `officer@demo.esp` (officer),
    `supplier.cotton@demo.esp` (supplier, `supplier_id=SUP-001`), `auditor@demo.esp` (auditor).
  - Databases + owning users: `supplier`, `provenance`, `compliance`, `document_ai`, `notification`, `risk_ml`; passwords from `<NAME>_DB_PASSWORD` in `.env`.
  - Compose services (logical hostnames): `postgres` (`pgvector/pgvector:pg18`), `kafka`
    (`apache/kafka:4.4.x`, KRaft single node, internal listener `kafka:9092`, host `29092`),
    `keycloak` (`start-dev --import-realm`, `KC_HOSTNAME=http://localhost:8180`, backchannel dynamic),
    `redis`, `minio`, `mailpit` — all with healthchecks; `otel-lgtm` under profile `full`.
  - Env files: `common.env` holds logical-host settings shared by services
    (`ESP_SECURITY_JWK_SET_URI=http://keycloak:8080/realms/esp/protocol/openid-connect/certs`,
    `OTEL_EXPORTER_OTLP_ENDPOINT`, `SPRING_KAFKA_BOOTSTRAP_SERVERS=kafka:9092`, …);
    `env/compose.env` and `env/kind.env` hold only what differs (`ESP_SECURITY_ISSUER`, CORS
    origins, `ESP_OTEL_ENABLED`).
  - `scripts/get-token.sh <username> [keycloak-base-url]` prints an access token via `esp-dev`.

- [ ] **Step 1:** Write the files. Compose `profiles`: services with no profile form `core`; `otel-lgtm` has `profiles: [full]`.
- [ ] **Step 2:** Verify infra: `docker compose up -d --wait` → all containers healthy.
- [ ] **Step 3:** Verify realm: `scripts/get-token.sh supplier.cotton@demo.esp | cut -d. -f2 | base64 -d` shows
  `"iss":"http://localhost:8180/realms/esp"`, `"aud"` containing `esp-api`, `"supplier_id":"SUP-001"`,
  `realm_access.roles` containing `supplier`; for `officer@demo.esp` there is no `supplier_id`.
- [ ] **Step 4:** Verify databases: `docker compose exec postgres psql -U supplier -d supplier -c 'select 1'` succeeds for each of the six DBs.
- [ ] **Step 5:** `docker compose down -v`; ADRs 0004 and 0005.
- [ ] **Step 6:** Commit `feat(deploy): add compose infrastructure and keycloak realm`.

---

### Task 5: supplier-service walking skeleton

**Files:**
- Create: `services/supplier/build.gradle.kts`, `SupplierApplication.java`,
  `me/MeController.java`, `me/MeResponse.java`, `src/main/resources/application.yml`,
  `src/main/resources/db/migration/.gitkeep`, `deploy/config/supplier.env`
- Test: `me/MeControllerTest.java`, `SupplierApplicationIT.java`, `KeycloakTokenIT.java`

**Interfaces:**
- Consumes: `CurrentUser`, `Role`, `PlatformSecurityProperties` (Task 2), defaults (Task 3).
- Produces: `GET /api/suppliers/me` → `200 {"userId": string, "roles": ["SUPPLIER"], "supplierId": "SUP-001" | null}` (`record MeResponse(String userId, List<String> roles, @Nullable String supplierId)`, roles sorted).
- Config: datasource `jdbc:postgresql://postgres:5432/supplier`, user/password from env; Flyway enabled.

- [ ] **Step 1: Write failing tests**

```java
// MeControllerTest (@WebMvcTest + security auto-config imported)
@Test void supplierSeesOwnSupplierId()    // jwt with supplier role + supplier_id SUP-001 → $.supplierId == "SUP-001", $.roles == ["SUPPLIER"]
@Test void officerHasNullSupplierId()     // $.supplierId is null, status 200
@Test void anonymousIs401()

// SupplierApplicationIT (@SpringBootTest + Testcontainers Postgres via @ServiceConnection)
@Test void readinessIsUpWithDatabase()   // GET /actuator/health/readiness → UP, components contain db

// KeycloakTokenIT — real Keycloak container importing deploy/keycloak/realm-esp.json
// Public issuer deliberately differs from the JWKS host (Review Focus 1):
//   KC_HOSTNAME = http://localhost:<mapped-port>, esp.security.jwk-set-uri = container-internal URL
@Test void realTokenFromRealmIsAcceptedAndClaimsMapped()  // password grant via esp-dev → GET /api/suppliers/me → SUP-001
@Test void tokenForOtherAudienceIsRejected()              // token from a client without esp-api audience → 401
```

- [ ] **Step 2:** `./gradlew :services:supplier:test` — expect FAIL.
- [ ] **Step 3:** Implement controller and config.
- [ ] **Step 4:** `./gradlew :services:supplier:check` — expect PASS.
- [ ] **Step 5:** Commit `feat(supplier): add walking skeleton with identity endpoint`.

---

### Task 6: gateway

**Files:**
- Create: `services/gateway/build.gradle.kts`, `GatewayApplication.java`, `RouteConfig.java`,
  `RateLimitConfig.java`, `RequestIdFilter.java`, `application.yml`, `deploy/config/gateway.env`,
  `docs/adr/0006-spring-cloud-gateway-server-webmvc.md`,
  `docs/adr/0007-platform-service-discovery-no-eureka.md`
- Test: `GatewayRoutingIT.java`, `GatewayRateLimitIT.java`, `GatewayCorsTest.java`

**Interfaces:**
- Consumes: platform-starter security (gateway is also a resource server).
- Produces:
  - Route `/api/suppliers/**` → `${SUPPLIER_URL:http://supplier:8080}` (path unchanged). Later
    phases add routes the same way; upstream URLs only via env.
  - `/api/public/**` permitted without a token (consumer pages, later phases).
  - `X-Request-Id` added if absent (UUID), forwarded upstream and echoed in the response.
  - `Authorization` header forwarded unchanged (token relay).
  - Rate limit (Redis-backed, Bucket4j or the server-webmvc rate-limit filter — check context7):
    key = JWT `sub` when authenticated, else client IP (respecting `X-Forwarded-For` only from
    trusted proxies); defaults 50 req/s burst 100 authenticated, 10 req/s burst 20 anonymous,
    configurable via `ESP_RATELIMIT_*`; 429 as problem+json with `Retry-After`.
  - CORS allowed origins from `ESP_CORS_ALLOWED_ORIGINS` (comma list).

- [ ] **Step 1: Write failing tests** (WireMock as the supplier upstream, Testcontainers Redis, JWTs via `PlatformJwtDecoders` against a WireMock-served JWKS or `@MockitoBean JwtDecoder`)

```java
@Test void routesSupplierRequestsUpstreamWithTokenAndRequestId()  // WireMock verify: path /api/suppliers/me, Authorization present, X-Request-Id present
@Test void keepsCallerRequestId()                                 // sends X-Request-Id: abc → upstream and response carry abc
@Test void missingTokenIs401ProblemJsonAndNeverHitsUpstream()     // WireMock verify 0 calls
@Test void expiredTokenIs401ProblemJson()
@Test void upstreamDownIs503ProblemJson()                         // stop WireMock → 503, problem+json
// GatewayRateLimitIT (capacity set to 3 in test properties)
@Test void fourthRequestFromSameUserIs429WithRetryAfter()
@Test void differentUsersHaveSeparateBuckets()
@Test void anonymousClientsAreKeyedByIp()                         // two IPs via trusted X-Forwarded-For → independent buckets (Review Focus 5)
// GatewayCorsTest
@Test void preflightFromAllowedOriginSucceeds()
@Test void preflightFromOtherOriginIsRejected()
```

- [ ] **Step 2:** `./gradlew :services:gateway:test` — expect FAIL.
- [ ] **Step 3:** Implement. Use `spring-cloud-starter-gateway-server-webmvc`; check Spring Cloud
  2026.0 property prefixes in context7.
- [ ] **Step 4:** `./gradlew :services:gateway:check` — expect PASS.
- [ ] **Step 5:** ADR 0006 (server-webmvc vs WebFlux gateway: virtual threads make blocking I/O
  cheap, same programming model as the services) and ADR 0007 (no Eureka/Config Server:
  discovery is Docker DNS / Kubernetes Services; config is env files / ConfigMaps; when Eureka
  would be right).
- [ ] **Step 6:** Commit `feat(gateway): add routing, jwt validation and rate limiting`.

---

### Task 7: Container images and the one-command Compose stack

**Files:**
- Create: `deploy/docker/java-service.Dockerfile`, `deploy/compose/compose.services.yaml`,
  `scripts/smoke.sh`, `.dockerignore`, `docs/adr/0008-container-images.md`
- Modify: `compose.yaml` (include services), `Makefile` (`up`, `smoke`, `logs`)

**Interfaces:**
- Produces:
  - Dockerfile with `ARG SERVICE` (e.g. `supplier`): build stage `eclipse-temurin:25-jdk`
    running `./gradlew :services:${SERVICE}:bootJar` with BuildKit cache mounts for
    `~/.gradle`; extract layers with `java -Djarmode=tools -jar app.jar extract --layers --launcher`;
    runtime `eclipse-temurin:25-jre`, non-root user, `EXPOSE 8080`.
  - Compose services `gateway` (host `8080`) and `supplier` (no host port), `env_file`:
    `deploy/config/common.env`, `deploy/config/env/compose.env`, `deploy/config/<svc>.env`, `.env`;
    `depends_on` with `condition: service_healthy` on postgres/keycloak/redis; container
    healthcheck on `/actuator/health/readiness`.
  - `scripts/smoke.sh <api-base> <keycloak-base>` exits non-zero on any failure and checks:
    gateway readiness 200; `GET /api/suppliers/me` without token → 401 problem+json; supplier
    token → 200 with `"supplierId":"SUP-001"`; officer token → `"supplierId":null`.
  - `make up` = `cp -n .env.example .env; docker compose up -d --build --wait`;
    `make smoke` = `scripts/smoke.sh http://localhost:8080 http://localhost:8180`.

- [ ] **Step 1:** Write the files.
- [ ] **Step 2:** Verify cold start (Review Focus 2): `docker compose down -v && make up && make smoke` → smoke prints all checks OK, no manual restarts.
- [ ] **Step 3:** Verify images: `docker run --rm --entrypoint id esp/supplier` shows a non-root uid; image size reported in ADR 0008.
- [ ] **Step 4:** Verify full profile: `docker compose --profile full up -d --wait`, make a smoke request, then Grafana (`http://localhost:3000`) → Explore → Tempo shows a trace spanning `gateway` → `supplier`.
- [ ] **Step 5:** ADR 0008 (multi-stage Dockerfile with layered jar vs Jib vs Buildpacks: one-command build with no host JDK, layer caching, non-root).
- [ ] **Step 6:** Commit `feat(deploy): run gateway and supplier in compose with smoke test`.

---

### Task 8: kind cluster and Helm deployment

**Files:**
- Create: `deploy/kind/cluster.yaml`, `scripts/kind-up.sh`, `scripts/kind-deploy.sh`,
  `deploy/helm/service/**` (Chart.yaml, values.yaml, templates: deployment, service, configmap,
  httproute, `_helpers.tpl`), `deploy/helm/esp/**` (Chart.yaml with `service` dependency aliased
  `gateway` and `supplier`, values.yaml, templates for infra below),
  `docs/adr/0009-gateway-api-envoy-gateway.md`, `docs/adr/0010-operators-strimzi-cloudnativepg.md`
- Modify: `Makefile` (`kind-up`, `kind-deploy`, `kind-smoke`, `kind-down`)

**Interfaces:**
- Produces:
  - `cluster.yaml`: single control-plane + 1 worker, `extraPortMappings` containerPort `30080` → hostPort `8088`.
  - `kind-up.sh`: creates cluster `esp` if missing; installs (pinned chart versions in
    `scripts/tools.versions`) Gateway API CRDs + Envoy Gateway, Strimzi operator, CloudNativePG
    operator; waits for all to be Available. Idempotent.
  - `kind-deploy.sh`: builds images via the Task 7 Dockerfile, `kind load docker-image`; creates
    Secret `esp-secrets` from `.env`; `helm upgrade --install esp deploy/helm/esp` passing env
    files with `--set-file config.common=deploy/config/common.env,config.env=deploy/config/env/kind.env,gateway.config.service=deploy/config/gateway.env,supplier.config.service=deploy/config/supplier.env`; waits for rollout.
  - Umbrella infra: CNPG `Cluster` `postgres` (1 instance, image with pgvector) + managed roles
    and `Database` resources for the six DBs; Strimzi `Kafka` (KRaft, `KafkaNodePool` 1 node);
    Keycloak Deployment (`KC_HOSTNAME=http://auth.esp.localhost:8088`, realm import from a
    ConfigMap generated from `deploy/keycloak/realm-esp.json` via `.Files` — copy the realm file
    into the chart in `kind-deploy.sh` or reference it with `--set-file`); Redis; MinIO; Mailpit;
    otel-lgtm; `Gateway` (Envoy, NodePort 30080) and `HTTPRoute`s: `esp.localhost` → gateway,
    `auth.esp.localhost` → keycloak.
  - Logical-host aliases so `deploy/config/*.env` works unchanged: Services named `postgres`
    (→ CNPG `postgres-rw`), `kafka` (→ Strimzi bootstrap), `keycloak`, `redis`, `minio`,
    `mailpit`, `otel-lgtm`.
  - Generic `service` chart: Deployment (non-root securityContext, resources requests/limits,
    liveness/readiness probes on the actuator paths, `envFrom` the ConfigMap + `esp-secrets`),
    Service on 8080, ConfigMap rendered from the passed env-file contents (skip blank/comment
    lines).

- [ ] **Step 1:** Write the files.
- [ ] **Step 2:** Verify charts statically: `helm lint deploy/helm/esp` and
  `helm template esp deploy/helm/esp --set-file … | kubeconform -strict -summary -ignore-missing-schemas` → 0 errors.
- [ ] **Step 3:** Verify on a cluster: `make kind-up kind-deploy` then
  `make kind-smoke` (= `scripts/smoke.sh http://esp.localhost:8088 http://auth.esp.localhost:8088`) → all checks OK.
- [ ] **Step 4:** Verify config parity: `kubectl get cm -l app.kubernetes.io/instance=esp -o yaml` contains the same keys as `deploy/config/common.env`.
- [ ] **Step 5:** ADR 0009 (Gateway API + Envoy Gateway; ingress-nginx retired March 2026;
  Envoy edge vs Spring Cloud Gateway app edge — different jobs) and ADR 0010 (operators for Kafka
  and Postgres vs hand-written StatefulSets).
- [ ] **Step 6:** Commit `feat(deploy): deploy platform skeleton to kind with helm`.

---

### Task 9: Tilt inner loop

**Files:**
- Create: `Tiltfile`
- Modify: `Makefile` (`dev`)

**Interfaces:**
- Consumes: Task 7 Dockerfile, Task 8 charts and scripts.
- Produces: `tilt up` against kind context `kind-esp`: `docker_build` per service with the shared
  Dockerfile, `helm_resource`/`k8s_yaml(helm(...))` for the umbrella chart with the same
  `--set-file` values as `kind-deploy.sh`, port-forward-free access through `esp.localhost:8088`,
  resource dependencies so services wait for infra; refuses to run against any non-`kind-esp` context.

- [ ] **Step 1:** Write the Tiltfile.
- [ ] **Step 2:** Verify: `.tools/bin/tilt ci` exits 0 with all resources ready; then edit `MeController` and confirm (`tilt up`) the supplier pod is rebuilt and `make kind-smoke` passes.
- [ ] **Step 3:** Commit `feat(dev): add tilt workflow for kind`.

---

### Task 10: CI

**Files:**
- Create: `.github/workflows/ci.yml`, `.github/workflows/k8s.yml`, `.github/dependabot.yml`

**Interfaces:**
- Produces:
  - `ci.yml` (on PR + push to `rebuild`/`main`): job `build` — JDK 25 (temurin), Gradle cache,
    `./gradlew check` (Testcontainers runs on `ubuntu-latest`), upload test + JaCoCo reports;
    job `compose-smoke` (needs build) — `cp .env.example .env && docker compose up -d --build --wait && scripts/smoke.sh …`, dump `docker compose logs` on failure.
  - `k8s.yml` (on PR touching `deploy/**`, `services/**`, `scripts/**`, nightly): `make tools`,
    `helm lint`, `helm template | kubeconform -strict`, then kind via `scripts/kind-up.sh` +
    `scripts/kind-deploy.sh` + `scripts/smoke.sh` against `esp.localhost:8088`; dump pod logs and
    `kubectl get events` on failure.
  - Dependabot for Gradle, GitHub Actions, Docker.

- [ ] **Step 1:** Write the workflows; pin action versions to major tags verified on their release pages.
- [ ] **Step 2:** Verify locally that each job's commands pass on a clean checkout
  (`git clean -xdf -e .tools` then the job's commands); validate workflow syntax with
  `docker run --rm -v "$PWD":/repo -w /repo rhysd/actionlint:latest`.
- [ ] **Step 3:** Commit `ci: add build, compose smoke and kind workflows`.
- [ ] **Step 4:** After the owner pushes the branch, confirm all three jobs are green
  (`gh run list --branch feat/phase-1-foundation`). Pushing is the owner's call — ask first.

---

### Task 11: README and architecture overview

**Files:**
- Create: `README.md` (replace), `docs/architecture/overview.md`, `docs/adr/README.md` (index)

**Interfaces:**
- Produces: README with: one-paragraph pitch, current status (phase 1 of 8, honest about what's
  built), prerequisites (Docker only for Compose; `make tools` for kind), `make up` /
  `make smoke` / demo logins table / URLs table, `make kind-up kind-deploy kind-smoke`, `make dev`,
  repo layout, link to the design spec and ADR index. `overview.md`: a Mermaid diagram of the
  phase-1 runtime (browser → Envoy/ports → gateway → supplier; Keycloak; Postgres; Kafka; Redis;
  LGTM) and the target diagram from the spec, clearly labelled "target".

- [ ] **Step 1:** Write the docs. Every command in the README must be one you ran in Tasks 4–9.
- [ ] **Step 2:** Verify: follow the README from a fresh clone in a temp dir
  (`git clone . "$(mktemp -d)" && cd … && make up && make smoke`) → OK;
  Mermaid renders (paste into GitHub preview or `npx @mermaid-js/mermaid-cli` from the scratchpad).
- [ ] **Step 3:** Commit `docs: add readme and architecture overview for phase 1`.

---

## Phase exit criteria

- `./gradlew check` green; `make up && make smoke` green from a fresh clone; `make kind-up
  kind-deploy kind-smoke` green; `tilt ci` green; CI workflows green on the pushed branch.
- ADRs 0001–0010 written. README accurate.
- Out of scope for this phase (next plans): Kafka producers/consumers and the outbox, domain
  model, frontend app, ML, AI, Pact/E2E/load tests, Argo CD, Cloudflare tunnel.
