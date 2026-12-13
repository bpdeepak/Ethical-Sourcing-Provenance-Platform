# Phase 2c — Screens Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** the first real screens for supplier and provenance: officers review suppliers and
certificates and trace/verify assets; suppliers record, transform, ship and receive batches; auditors
read suppliers. Designed in the agreed "Field" direction with light and dark themes, served same-origin
on Compose and kind, plus the backend changes the screens need and the 2c gaps from 2a/2b.

**Architecture:** static HTML mockups are approved by the owner first and freeze the design tokens. The
backend then gains a supplier directory, a richer trace, 404/503 fixes and committed OpenAPI
snapshots. A React SPA in `frontend/` (served by nginx, `/api/` proxied to the gateway; Envoy splits `/`
and `/api` on kind) logs in with Keycloak through `oidc-client-ts` (PKCE, tokens in memory), calls the
gateway through `openapi-fetch` with types generated from the snapshots, and caches with TanStack Query.

**Tech Stack:** React 19, Vite 8, TypeScript, TanStack Router/Query/Table, Tailwind v4 + shadcn/ui,
lucide-react, `@fontsource` Figtree + Geist Mono, `oidc-client-ts` + `react-oidc-context`,
`openapi-typescript` + `openapi-fetch`, Vitest + Testing Library + MSW, Playwright + `@axe-core/playwright`,
nginx-unprivileged; backend as in 2b (Spring Boot 4.2, Spring Data JDBC, springdoc 3.2).

**Spec:** `docs/superpowers/specs/2026-12-13-phase-2c-screens-design.md` (approved 2026-12-13), parent
`docs/superpowers/specs/2026-12-12-provenance-platform-rebuild-design.md` §5, §6.10, §10a.

## Global Constraints

- Branch `feat/phase-2c-screens` (cut from `main` c71537f, design doc committed as d369ec9). The owner
  opens and merges the PR. Individual conventional commits, subject ≤ 72 chars, no AI attribution.
- **Task 1 is a gate:** no frontend code before the owner approves the mockups. Backend tasks 2–7 may run
  while waiting.
- npm only (no pnpm, no global installs). Pin exact versions in `frontend/package.json` (`npm view <pkg>
  version` at the time of the task); commit `package-lock.json`. Use context7 before writing against:
  TanStack Router file-based routes, Tailwind v4 `@theme`/CSS-first config, shadcn/ui with Tailwind v4,
  `oidc-client-ts`/`react-oidc-context` silent renew, `openapi-fetch` middleware, MSW 2, Playwright
  config, Gateway API `PathPrefix` matches.
- Unslop rules for every screen (design §5.2): near-neutral surfaces, moss accent (text contrast ≥ 4.5:1
  in both themes), three text roles, hairlines at 6–10 % of text colour, 4 px grid, nav rows 32–36,
  radii controls 8–10 / cards 12–16, Figtree 400/500 (600 rare), Geist Mono for ids/hashes/quantities,
  sentence case, tabular figures, lucide 16 px stroke 1.5, easing `cubic-bezier(0.22, 1, 0.36, 1)`,
  no gradients/glows/emoji/uppercase tracked labels/exclamation marks; every status = icon + word + colour.
- Honest data: no product names, process types or yield verdicts; asset ids shown as the first 8 hex chars
  in mono with the full UUID in `title` and a copy button; quantities formatted `1,200 kg` (en-IN grouping
  not used; `Intl.NumberFormat('en', {maximumFractionDigits: 3})`).
- Problem types (base `https://errors.ethicalsource.dev/`): new `trace-timeout` (503, `Retry-After: 5`);
  existing `graph-too-large` (422) now only for the node cap; writes on invisible assets answer 404
  `not-found`.
- Ports: Compose frontend `127.0.0.1:${FRONTEND_HOST_PORT:-8090}`; Vite dev 5173; Keycloak Compose
  `http://localhost:8180/realms/esp`, kind `http://auth.esp.localhost:8088/realms/esp`; SPA client
  `esp-spa`. Never touch host ports 5432, 6379, 8080 (other projects); use `GATEWAY_HOST_PORT=18080`
  for local checks.
- Provenance ITs extend `ProvenanceIT` only (no per-test properties or `@MockitoBean`); every write
  stubs `stubEligible(...)`. Supplier ITs reuse an existing context (`SupplierApiIT`).
- Agents cannot read `.env*`: verify with `docker compose --env-file <scratch env>` like 2b.
- Comments one line, explain why. ADRs in Task 15.

## Review Focus

1. **Retry after a timeout or a double click** must not create two ledger events: the form keeps one
   `requestId` per open form and reuses it on retry → test in Task 12 (`retriesReuseRequestId`).
2. **Former holder opens an asset or trace**: nulls render "Not visible to you", never back-filled from
   the directory → test in Task 10 (`redactedFieldsAreNeverFilledFromDirectory`).
3. **Compliance check fails mid-write** (422 reasons / 503 `Retry-After`): the form keeps its input and
   shows each reason; retry works → test in Task 12 (`ineligibleShowsReasonsAndKeepsInput`,
   `supplierDownShowsRetryAndKeepsRequestId`).
4. **Token expires while a form is open**: silent renew; if renew fails the user signs in again and
   returns to the same route → test in Task 9 (`renewFailureRedirectsBackToRoute`).
5. **Diamond lineage** (one input reached by two paths) shows once with an "also used in" link, and
   very large quantities (`999999999999999.999`) don't overflow cards → tests in Task 10
   (`diamondInputRendersOnce`, `longQuantityFitsMergeCard`).

---

### Task 1: Mockups and the owner's sign-off (gate)

**Files:**
- Create: `docs/design/tokens.css` (light + dark CSS variables, the single token source)
- Create: `docs/design/mockups/officer-asset.html`, `supplier-transform.html`, `officer-suppliers.html`,
  `officer-supplier-detail.html` (each with a light/dark toggle, linking `../tokens.css`)
- Working copies go to the brainstorm companion's `screen_dir` for review.

**Interfaces:**
- Produces: `tokens.css` variable names that Task 8 copies verbatim: `--bg`, `--bg-sunken`, `--surface`,
  `--surface-raised`, `--hairline`, `--text`, `--text-2`, `--text-muted`, `--accent`, `--accent-ink`,
  `--on-accent`, `--positive`, `--warning`, `--negative`, `--radius-control`, `--radius-card`, `--font-ui`,
  `--font-mono`, `--ease`.

- [ ] **Step 1: Write `tokens.css`** from design §5.2: graphite ramp with a faint sage tint for surfaces,
  moss accent; check every text/surface pair and accent/on-accent pair ≥ 4.5:1 in both themes (write the
  ratios as one-line comments next to the pairs).
- [ ] **Step 2: Build the four mockups** with seed-shaped data: suppliers and sites exactly as `scripts/seed-demo.sh` creates them:
  Green Valley Cotton Co-op / Green Valley Farm (SUP-001), Deccan Spinning Mills / Deccan Spinning Mill
  (SUP-002), Coastal Weavers / Coastal Weaving Mill (SUP-003), Indigo Garments / Indigo Garment Factory
  (SUP-004); materials COTTON → YARN → FABRIC → GARMENT; 13 events.
  Officer asset screen shows the place-led trace with merge cards, the chain check and the chain strip;
  supplier transform screen shows input picker, site, outputs and the live merge-card preview; suppliers
  list uses a table; supplier detail shows certificates with Verified / Submitted / Expired / Rejected.
- [ ] **Step 3: Run the unslop checklist** on each (the list at the end of the unslop skill) and fix what
  fails.
- [ ] **Step 4: Show the owner** in the companion (both themes) and iterate until approved. **Stop here
  until the owner says the mockups are approved.**
- [ ] **Step 5: Commit**

```bash
git add docs/design
git commit -m "docs: add approved 2c mockups and design tokens"
```

### Task 2: Writes on unseen assets answer 404; verify hides counts from former holders

**Files:**
- Modify: `services/provenance/src/main/java/com/ethicalsource/provenance/asset/AssetCommands.java`
- Modify: `services/provenance/src/main/java/com/ethicalsource/provenance/asset/web/AssetQueryController.java`
- Modify: `services/provenance/src/main/java/com/ethicalsource/provenance/ledger/VerifyResult.java`
- Test: `services/provenance/src/test/java/com/ethicalsource/provenance/asset/VisibilityIT.java`

**Interfaces:**
- Consumes: `AssetVisibility.canSee(CurrentUser, UUID)`, `AssetQueries.requireVisible`.
- Produces: `VerifyResult(boolean valid, @Nullable Integer eventsChecked, @Nullable Broken firstBroken)`;
  `eventsChecked` is null for a supplier that is neither holder nor consignee.

- [ ] **Step 1: Write failing tests** in `VisibilityIT`:
  - `shipOnAssetNeverSeenIs404` — SUP-003 ships an asset only SUP-001 ever touched → 404
    `type …/not-found`; no ledger row added.
  - `receiveAndCancelOnUnseenAssetAre404` — same for receipt and cancel.
  - `formerHolderMayStillGet409OnAssetItSees` — SUP-001 ships to SUP-002, SUP-002 receives, SUP-001 ships
    again → 409 `not-holder` (it can see the asset, so the real reason is safe).
  - `verifyHidesEventCountFromFormerHolder` — after the handover SUP-001's verify returns
    `eventsChecked == null`, `valid == true`; officer and SUP-002 get the number.
- [ ] **Step 2: Run** `./gradlew :services:provenance:test --tests '*VisibilityIT'` → the four fail.
- [ ] **Step 3: Implement.** In `AssetCommands.ship/receive/cancel/transform`, before `execute`, throw
  `NotFoundException` for each referenced asset the user cannot see (`visibility.canSee`); keep this
  outside the transaction like the replay lookup. In the verify endpoint, null the count unless the
  caller is officer, holder or consignee (reuse `AssetQueries.seesCustody`, made package-visible).
- [ ] **Step 4: Run** the provenance tests → all pass.
- [ ] **Step 5: Commit** `fix(provenance): answer 404 for writes on assets the caller cannot see`

### Task 3: Timeouts answer 503 `trace-timeout`; TRANSFORM shares `record()`

**Files:**
- Create: `services/provenance/src/main/java/com/ethicalsource/provenance/lineage/TraceTimeoutException.java`
- Modify: `lineage/LineageQueries.java` (`guarded`), `ledger/ChainVerifier.java`, `web/EthicsAdvice.java`
  or a new `web/LineageAdvice.java`, `asset/AssetLedgerWriter.java`
- Test: `lineage/LineageQueriesIT.java`, `ledger/ChainVerifierIT.java`, `asset/TransformIT.java`

**Interfaces:**
- Produces: `TraceTimeoutException extends PlatformException` → 503, type `trace-timeout`, header
  `Retry-After: 5`.

- [ ] **Step 1: Write failing tests:**
  - `LineageQueriesIT.statementTimeoutIs503TraceTimeout` — run the trace with the statement timeout forced
    tiny through the test's own `JdbcClient` (`SET LOCAL statement_timeout = 1` inside the same tx via a
    helper on `LineageQueries` that takes the timeout, no new Spring properties) on a 2,000-node chain;
    expect `TraceTimeoutException`.
  - `ChainVerifierIT.verifyTimeoutIs503NotServerError` — same forcing on `verify` → HTTP 503,
    `Retry-After: 5`, type `trace-timeout` (today 500).
  - `TransformIT` keeps passing unchanged (refactor safety net).
- [ ] **Step 2: Run** them → the two new ones fail.
- [ ] **Step 3: Implement.** `guarded` maps `QueryTimeoutException` to `TraceTimeoutException`; wrap
  `ChainVerifier.verify`'s queries the same way (touching/load/checkHeads); `GraphTooLargeException` stays
  only for the node cap. Pull TRANSFORM's ~35 duplicated lines in `AssetLedgerWriter.transform` into the
  existing `record(...)` by passing the per-asset roles list.
- [ ] **Step 4: Run** `./gradlew :services:provenance:test` → green.
- [ ] **Step 5: Commit** `fix(provenance): map trace and verify timeouts to 503` and a separate
  `refactor(provenance): share record() with transform`.

### Task 4: Trace carries site, event type and time

**Files:**
- Modify: `lineage/LineageGraph.java`, `lineage/LineageQueries.java`, `asset/AssetQueries.java`
  (`redactRoot`)
- Test: `lineage/LineageQueriesIT.java`, `asset/VisibilityIT.java`

**Interfaces:**
- Produces (JSON shape the frontend uses):
  - `Node(UUID id, String material, BigDecimal quantity, String unit, @Nullable String holderSupplierId,
    String status, int depth, LedgerType originType, @Nullable UUID originSiteId, Instant originAt,
    String originActorSupplierId)` — origin = the CREATE or TRANSFORM event that produced the asset.
  - `Edge(UUID parent, UUID child, UUID eventId, @Nullable UUID siteId, Instant recordedAt)`.

- [ ] **Step 1: Write failing tests:**
  - `traceNodesCarryTheirOrigin` — cotton → yarn → fabric chain: each node's `originType`
    (`CREATE`/`TRANSFORM`), `originSiteId` = site used in that write, `originAt` = its `occurred_at`,
    `originActorSupplierId` = the writer.
  - `traceEdgesCarrySiteAndTime` — each edge has the TRANSFORM's site and time.
  - `formerHolderTraceRootKeepsOriginButHidesHolder` — in `VisibilityIT`: root node of a
    former holder's trace has `holderSupplierId == null`; its origin fields stay (history up to their own
    event is theirs, design §5.3), and ancestors are unchanged.
  - The existing diamond-DAG test still returns each asset once.
- [ ] **Step 2: Run** → fail.
- [ ] **Step 3: Implement** with one extra join per query (no N+1): nodes join `ledger_event_asset`
  (role `CREATED`/`OUTPUT`) → `ledger_event`; edges join `ledger_event` on `event_id`. Check with
  `EXPLAIN (ANALYZE)` on the seed-sized and the 10k diamond fixture from ADR 0016 that the walk stays
  < 50 ms; paste the plan into `docs/adr/assets/0016-trace-explain-2c.txt`.
- [ ] **Step 4: Run** the provenance tests → green.
- [ ] **Step 5: Commit** `feat(provenance): carry origin site and time in trace results`

### Task 5: Supplier directory

**Files:**
- Create: `services/supplier/src/main/java/com/ethicalsource/supplier/directory/DirectoryQueries.java`,
  `directory/web/DirectoryController.java`, `directory/DirectoryEntry.java`, `directory/package-info.java`
- Test: `services/supplier/src/test/java/com/ethicalsource/supplier/supplier/SupplierApiIT.java`
  (add methods; no new context)

**Interfaces:**
- Produces: `GET /api/suppliers/directory?q=&ids=` (any of OFFICER, SUPPLIER, AUDITOR) →
  `List<DirectoryEntry>`; `DirectoryEntry(String id, String name, String country, List<DirectorySite>
  sites)`, `DirectorySite(UUID id, String name, SiteKind kind, BigDecimal latitude, BigDecimal longitude)`.
  Statuses APPROVED and BANNED only; at most 200 entries ordered by name; `ids` (comma list, ≤ 100) and
  `q` (name substring, LIKE-escaped as in `SupplierService.list`) are optional filters.

- [ ] **Step 1: Write failing tests** in `SupplierApiIT`:
  - `directoryListsApprovedAndBannedOnly` — pending and rejected suppliers absent.
  - `directoryHidesPrivateFields` — JSON has no `trustScore`, `status`, `contactEmail` keys.
  - `directoryOpenToEveryRoleButNotAnonymous` — supplier/auditor/officer 200; no token 401.
  - `directoryFiltersByIdsAndName` — `ids=SUP-A,SUP-B` returns those two; `q=%` matches literally.
  - `directoryPathIsNotTreatedAsSupplierId` — `/api/suppliers/directory` never hits `get(id)`.
- [ ] **Step 2: Run** `./gradlew :services:supplier:test --tests '*SupplierApiIT'` → fail.
- [ ] **Step 3: Implement** with `JdbcClient`: one query over `supplier` + `site` (LEFT JOIN, ordered),
  grouped in Java. Keep `ModularityTest` green (`directory` depends on nothing but the platform starter).
- [ ] **Step 4: Run** the supplier tests → green.
- [ ] **Step 5: Commit** `feat(supplier): add directory of approved suppliers`

### Task 6: Committed OpenAPI snapshots

**Files:**
- Create: `frontend/openapi/supplier.json`, `frontend/openapi/provenance.json` (generated)
- Test: `SupplierApiIT.openApiSnapshotIsCurrent` (new method, existing context);
  `services/provenance/src/test/java/com/ethicalsource/provenance/OpenApiSnapshotIT.java` (extends `ProvenanceIT`)

**Interfaces:**
- Produces: snapshot files with keys sorted and 2-space indentation; regenerated by running the tests
  with `-Desp.openapi.update=true` (a JVM system property read by the test, not a Spring property).

- [ ] **Step 1: Write the tests:** fetch `/api/{svc}/v3/api-docs`, normalise (sorted keys, servers block
  removed), compare with the file; on mismatch fail with "OpenAPI snapshot out of date: rerun with
  -Desp.openapi.update=true"; with the property set, write the file and pass.
- [ ] **Step 2: Run** both without the file → fail; with the property → files written; rerun without →
  pass.
- [ ] **Step 3: Add** a doc line to `README.md` "Behaviours worth knowing": how to refresh snapshots.
- [ ] **Step 4: Commit** `build: commit OpenAPI snapshots and fail on drift`

### Task 7: Gateway, seed and index gaps

**Files:**
- Modify: `services/gateway/src/test/java/com/ethicalsource/gateway/GatewayRoutingIT.java`
- Modify: `scripts/seed-demo.sh`
- Modify (only if Step 4 shows a seq scan): `services/provenance/src/main/resources/db/migration/V3__asset_list_index.sql`

- [ ] **Step 1: Test** `provenanceUpstreamDownIs503ProblemJson` mirroring
  `upstreamDownIs503ProblemJson` with `GatewayTestInfra.PROVENANCE.stop()` and `GET /api/provenance/assets`.
  It must run last or restart the server in `@AfterEach` (WireMock servers are static).
- [ ] **Step 2: Run** `./gradlew :services:gateway:test` → pass (proves the existing route degrades).
- [ ] **Step 3: Seed:** add `need_id() { [[ -n "$1" && "$1" != null ]] || { echo "seed: expected an id for $2, got '$1'" >&2; exit 1; }; }`
  and call it on every id the script extracts with `jq -r` (suppliers, sites, certificates, assets). Run the seed
  twice on Compose: second run is a no-op.
- [ ] **Step 4: Index check:** `EXPLAIN` the supplier list query (`holder_supplier_id = :h OR
  consigned_to = :h`) on 50k assets; existing `asset_holder_idx` and `asset_consigned_to_idx` should give
  a `BitmapOr`. If they do, record the plan in the 2b gap note of ADR 0016 and add no migration; if not,
  add `V3__asset_list_index.sql`.
- [ ] **Step 5: Commit** `test(gateway): cover provenance upstream outage` and
  `fix(seed): fail fast when an extracted id is null`.

### Task 8: Frontend scaffold, tokens and themes

**Files:**
- Create: `frontend/package.json`, `vite.config.ts`, `tsconfig*.json`, `eslint.config.js`,
  `.prettierrc`, `index.html`, `public/config.js` (dev defaults), `src/main.tsx`, `src/styles/tokens.css`
  (copied from `docs/design/tokens.css`), `src/styles/app.css` (Tailwind v4 `@theme` mapping the
  tokens), `src/theme/ThemeProvider.tsx`, `src/theme/ThemeToggle.tsx`, `src/config.ts`,
  `src/test/setup.ts`, `components.json` (shadcn)
- Test: `src/theme/ThemeProvider.test.tsx`, `src/config.test.ts`

**Interfaces:**
- Produces: `type AppConfig = { authority: string; clientId: string; apiBase: string }`;
  `loadConfig(): AppConfig` reads `window.__ESP_CONFIG__` (set by `/config.js`) and throws a readable
  error when a key is missing; `useTheme(): { theme: 'light' | 'dark'; preference: 'system' | 'light' |
  'dark'; setPreference(p) }`, stored under `localStorage['esp.theme']`, applied as
  `document.documentElement.dataset.theme`.
- npm scripts: `dev`, `build`, `preview`, `lint`, `typecheck`, `test`, `gen:api`, `e2e`.

- [ ] **Step 1: Scaffold** Vite React-TS, add Tailwind v4, shadcn/ui (init only; add components as
  screens need them), fonts via `@fontsource/figtree` and `@fontsource/geist-mono`, lucide-react,
  Vitest + jsdom + Testing Library + MSW. Vite dev proxy `/api` → `http://localhost:18080`.
- [ ] **Step 2: Write failing tests:** `followsSystemUntilUserChooses`, `persistsChoiceAndAppliesDataTheme`,
  `noFlashOnLoad` (inline script in `index.html` sets `data-theme` before React mounts);
  `config.test.ts` `missingAuthorityThrowsReadableError`.
- [ ] **Step 3: Implement** `ThemeProvider`, `ThemeToggle`, `loadConfig`.
- [ ] **Step 4: Run** `npm run lint && npm run typecheck && npm test && npm run build` in `frontend/` → all
  pass.
- [ ] **Step 5: Commit** `feat(frontend): scaffold app with design tokens and themes`

### Task 9: Login, API client and the role-based shell

**Files:**
- Create: `src/auth/AuthProvider.tsx`, `src/auth/useSession.ts`, `src/api/client.ts`,
  `src/api/supplier.d.ts`, `src/api/provenance.d.ts` (generated), `src/api/problem.ts`,
  `src/app/router.tsx`, `src/app/Shell.tsx`, `src/app/Sidebar.tsx`, `src/app/Forbidden.tsx`,
  `src/routes/**` (TanStack file routes)
- Test: `src/auth/useSession.test.tsx`, `src/api/client.test.ts`, `src/app/Shell.test.tsx`

**Interfaces:**
- Produces:
  - `useSession(): { user: { name: string; roles: Role[]; supplierId: string | null }; signOut(): void }`,
    `type Role = 'officer' | 'supplier' | 'auditor'` (from the access token's realm roles).
  - `supplierApi` and `provenanceApi`: `createClient<paths>()` from `openapi-fetch` with a middleware that
    adds `Authorization: Bearer …` and `X-Request-Id`, and turns non-2xx into `ApiProblem`.
  - `class ApiProblem extends Error { status: number; type: string; title: string; detail?: string;
    reasons?: string[]; retryAfterSeconds?: number }`.
  - `requireRole(...roles: Role[])` route guard; landing routes: officer → `/suppliers`, auditor →
    `/suppliers`, supplier → `/my/assets`.
  - `queryClient` with `retry` off for 4xx and on (×2) for 503.

- [ ] **Step 1: Generate types:** `gen:api` = `openapi-typescript openapi/supplier.json -o
  src/api/supplier.d.ts && openapi-typescript openapi/provenance.json -o src/api/provenance.d.ts`.
- [ ] **Step 2: Write failing tests:**
  - `client.test.ts`: `addsBearerAndRequestId`, `problemJsonBecomesApiProblem` (422 with `reasons`),
    `retryAfterIsParsed` (503 `Retry-After: 5` → 5).
  - `useSession.test.tsx`: `rolesComeFromRealmAccess`, `renewFailureRedirectsBackToRoute`
    (renew error → `signinRedirect({ state: { returnTo: location } })`).
  - `Shell.test.tsx`: `officerSeesSuppliersAndAssets`, `supplierSeesOwnNavOnly`,
    `auditorSeesSuppliersOnly`, `wrongRoleGets403Page`.
- [ ] **Step 3: Implement.** `react-oidc-context` with `authority`/`client_id` from `loadConfig()`,
  `response_type: 'code'`, `automaticSilentRenew: true`, in-memory user store
  (`new WebStorageStateStore({ store: new InMemoryWebStorage() })`), `onSigninCallback` strips the query
  string. Shell per mockup: sidebar 248 px, top bar with theme toggle and user menu.
- [ ] **Step 4: Run** lint, typecheck, tests → pass.
- [ ] **Step 5: Commit** `feat(frontend): sign in with Keycloak and add role-based shell`

### Task 10: Provenance building blocks

**Files:**
- Create: `src/features/directory/useDirectory.ts`, `src/features/ledger/ChainStrip.tsx`,
  `src/features/ledger/ChainCheck.tsx`, `src/features/trace/MergeCard.tsx`,
  `src/features/trace/TraceList.tsx`, `src/features/trace/buildSteps.ts`, `src/ui/AssetId.tsx`,
  `src/ui/Quantity.tsx`, `src/ui/StatusBadge.tsx`, `src/ui/ProblemNotice.tsx`
- Test: one `*.test.tsx` next to each, plus `buildSteps.test.ts`

**Interfaces:**
- Consumes: trace shape from Task 4, directory from Task 5, `ApiProblem` from Task 9.
- Produces:
  - `useDirectory(ids?: string[]): { supplierName(id: string): string | null; siteName(id: string):
    string | null; entries: DirectoryEntry[] }` (cached 5 min).
  - `buildSteps(graph: LineageGraph): Step[]` where `type Step = { depth: number; kind: 'CREATE' |
    'TRANSFORM'; outputs: Node[]; inputs: Node[]; siteId: string | null; actor: string; at: string;
    alsoUsedIn: number[] }` — groups edges by `eventId`, one step per event, inputs deduplicated.
  - `<ChainStrip events={number} brokenAt?={number} />`, `<ChainCheck assetId />` (calls verify on mount
    and on "Re-verify"), `<MergeCard inputs outputs siteLabel />`, `<TraceList graph direction />`.

- [ ] **Step 1: Write failing tests:**
  - `buildSteps.test.ts`: `groupsEdgesByEvent`, `diamondInputRendersOnce` (input reached by two paths:
    one step, `alsoUsedIn` set), `createStepHasNoInputs`.
  - `MergeCard.test.tsx`: `showsTotalsPerUnit` ("1,200 kg in", "1,080 kg out"; mixed units listed per unit,
    never summed across units), `longQuantityFitsMergeCard` (`999999999999999.999` renders without
    horizontal overflow: `scrollWidth <= clientWidth`).
  - `TraceList.test.tsx`: `redactedFieldsAreNeverFilledFromDirectory` (holder null → "Not visible to you"
    even when the directory knows a name), `unknownSupplierShowsIdInMono`.
  - `ChainCheck.test.tsx`: `okShowsCountAndTime`, `brokenNamesFirstEventAndReason` (`HASH_MISMATCH` →
    "Event 3f9a1c2e: contents changed after it was recorded"), `hiddenCountReadsWithoutNumber`
    (`eventsChecked: null` → "Chain intact"), `traceTimeoutShowsRetry` (503 → retry button, no spinner
    loop).
  - `ChainStrip.test.tsx`: `brokenLinkIsAGapNotOnlyColour` (gap element present, `aria-label` says
    "link 4 of 13 broken").
- [ ] **Step 2: Run** `npm test` → fail.
- [ ] **Step 3: Implement** per the approved mockups; copy for reasons: `HASH_MISMATCH` "contents changed
  after it was recorded", `PREV_HASH_MISMATCH` "does not link to the event before it", `HEAD_MISMATCH`
  "asset's latest link does not match its last event".
- [ ] **Step 4: Run** → pass.
- [ ] **Step 5: Commit** `feat(frontend): add trace, merge card and chain check components`

### Task 11: Supplier admin screens (officer, auditor, supplier self-service)

**Files:**
- Create: `src/features/suppliers/SuppliersPage.tsx` (TanStack Table), `SupplierDetailPage.tsx`,
  `RegisterSupplierDialog.tsx`, `LifecycleActions.tsx`, `CertificatesPanel.tsx`, `TrustHistory.tsx`,
  `SitesPanel.tsx`, `src/features/me/MyProfilePage.tsx`, `src/features/me/MyCertificatesPage.tsx`, routes
- Test: `SuppliersPage.test.tsx`, `LifecycleActions.test.tsx`, `CertificatesPanel.test.tsx`,
  `MyProfilePage.test.tsx`

**Interfaces:**
- Consumes: `supplierApi`, `useSession`, `ApiProblem`, `StatusBadge`.
- Produces: `allowedTransitions(status: SupplierStatus): Array<'approve' | 'reject' | 'ban' |
  'reinstate'>` = PENDING → approve, reject; APPROVED → ban; BANNED → reinstate; REJECTED → none
  (mirrors `Supplier.requireStatus`). Reject/ban/reinstate require a reason (1–500 chars).

- [ ] **Step 1: Write failing tests:** `filtersByStatusAndSearchesByName` (query params sent),
  `pagesThroughResults`, `showsOnlyAllowedTransitions` (table over the four statuses),
  `reasonRequiredForRejectBanReinstate`, `conflictFromRaceShowsInline` (409 → message, list refetched),
  `certificateStatesReadWithoutColour` (Verified/Submitted/Expired/Rejected each has icon + word),
  `auditorSeesNoActionButtons`, `supplierEditsOwnSitesOnly` (`/me` id used, lat/long validated like
  `SiteRequest`: lat −90..90, long −180..180, ≤ 6 decimals).
- [ ] **Step 2: Run** → fail.
- [ ] **Step 3: Implement** per mockups; invalidate `['suppliers']` and `['supplier', id]` after writes.
- [ ] **Step 4: Run** → pass.
- [ ] **Step 5: Commit** `feat(frontend): add supplier and certificate screens`

### Task 12: Asset screens and ledger writes

**Files:**
- Create: `src/features/assets/AssetsPage.tsx` (officer: status + material filters; supplier: held and
  incoming tabs), `AssetDetailPage.tsx` (trace back, officer-only forward tab, chain check, events),
  `src/features/record/useLedgerWrite.ts`, `RecordHarvestPage.tsx`, `RecordTransformPage.tsx`,
  `ShipDialog.tsx`, `ReceiveDialog.tsx`, `CancelShipmentDialog.tsx`, routes
- Test: `useLedgerWrite.test.tsx`, `RecordTransformPage.test.tsx`, `ShipDialog.test.tsx`,
  `AssetDetailPage.test.tsx`

**Interfaces:**
- Consumes: Task 10 components, `provenanceApi`, `useDirectory`.
- Produces: `useLedgerWrite<TBody>(path, buildBody): { submit(): Promise<LedgerWriteResult>; requestId:
  string; pending: boolean; problem: ApiProblem | null }` — `requestId = crypto.randomUUID()` once per
  mounted form; reset only after success.

- [ ] **Step 1: Write failing tests:**
  - `useLedgerWrite.test.tsx`: `retriesReuseRequestId` (network error then retry → both requests carry the
    same `requestId`), `doubleClickSendsOnce`, `newFormGetsNewRequestId`.
  - `RecordTransformPage.test.tsx`: `onlyHeldActiveAssetsAreSelectable`, `atMostFiveOutputMaterials`
    (sixth distinct material disables "Add output" with the reason), `previewTotalsMatchInputs`,
    `ineligibleShowsReasonsAndKeepsInput` (422 `reasons: ['NO_VALID_CERTIFICATE_FOR_MATERIAL']` →
    "No valid certificate for YARN"-style copy per reason code, form values intact),
    `supplierDownShowsRetryAndKeepsRequestId` (503 `Retry-After: 5` → "Compliance check unavailable, try
    again in 5 s").
  - `ShipDialog.test.tsx`: `consigneeComesFromDirectoryExcludingSelf`, `cannotShipToSelf`.
  - `AssetDetailPage.test.tsx`: `forwardTabOnlyForOfficer`, `graphTooLargeExplainsLimit` (422 → names the
    node limit, no partial list), `notFoundShowsPlain404` (also the new 404 on writes).
- [ ] **Step 2: Run** → fail.
- [ ] **Step 3: Implement** per mockups; invalidate `['assets']`, `['asset', id]`, `['trace', id]`,
  `['verify', id]` after each write; reason codes → copy map in `src/features/record/reasons.ts`
  covering `SUPPLIER_NOT_APPROVED`, `SUPPLIER_BANNED`, `NO_VALID_CERTIFICATE_FOR_MATERIAL`,
  `SITE_NOT_OWNED`, `UNKNOWN_SUPPLIER` (unknown codes shown raw).
- [ ] **Step 4: Run** → pass.
- [ ] **Step 5: Commit** `feat(frontend): add asset screens and ledger write forms`

### Task 13: Run it on Compose and kind

**Files:**
- Create: `deploy/docker/frontend.Dockerfile` (Node build stage → `nginxinc/nginx-unprivileged`),
  `deploy/docker/frontend-nginx.conf` (SPA fallback, `/healthz`, `/api/` → `${GATEWAY_UPSTREAM}`,
  `/config.js` rendered at start from `ESP_AUTHORITY`, `ESP_CLIENT_ID`), `deploy/config/frontend.env`
- Modify: `deploy/compose/compose.services.yaml` (service `frontend`, port
  `127.0.0.1:${FRONTEND_HOST_PORT:-8090}:8080`), `deploy/keycloak/realm-esp.json` (`esp-spa`: add
  `http://localhost:8090/*` redirect and `http://localhost:8090` web origin),
  `deploy/helm/service` (route `pathPrefix` value + configurable probe path), `deploy/helm/esp/values.yaml`
  (frontend release with route `/`; gateway route `pathPrefix: /api`), `Chart.lock`, `Tiltfile`
  (frontend image + live update of `dist/`), `Makefile` (`frontend-dev`), `scripts/smoke.sh` (GET `/`
  returns the app shell; `/config.js` has the right authority), `.github/workflows/ci.yml` (job
  `frontend`: `npm ci`, `gen:api` + `git diff --exit-code src/api`, lint, typecheck, test, build)

- [ ] **Step 1: Compose:** `docker compose … up -d --build`, recreate the Keycloak container (realm imports
  once), run the seed, then `scripts/smoke.sh` → all checks pass including the new two; open
  `http://localhost:8090`, sign in as `officer@demo.esp`, see the suppliers list.
- [ ] **Step 2: kind:** `helm dependency update deploy/helm/esp`, `make chart-check`, `make kind-deploy`,
  smoke against `http://esp.localhost:8088` → pass; `/api/suppliers/me` still reaches the gateway
  (longest prefix wins), `/` serves the SPA.
- [ ] **Step 3: `tilt ci`** → healthy.
- [ ] **Step 4: Commit** `feat(deploy): serve the frontend on Compose and kind` (realm change may be its own
  `chore(keycloak): allow the Compose frontend origin`).

### Task 14: Browser E2E and accessibility

**Files:**
- Create: `frontend/playwright.config.ts`, `frontend/e2e/demo-slice.spec.ts`, `frontend/e2e/a11y.spec.ts`,
  `frontend/e2e/login.ts` (Keycloak login helper)
- Modify: `.github/workflows/ci.yml` (`compose-smoke` job runs `npx playwright test` after smoke, uploads
  the report)

- [ ] **Step 1: Write** `demo-slice.spec.ts`: SUP-001 records COTTON at Green Valley Farm, ships to Deccan
  Spinning Mills; SUP-002 receives, transforms into YARN, ships to Coastal Weavers; SUP-003 receives;
  officer opens the YARN asset, the trace shows COTTON at Green Valley Farm, the chain check says intact. Each
  step uses unique quantities so reruns don't collide with seed data.
- [ ] **Step 2: Write** `a11y.spec.ts`: axe on the four mockup screens in both themes → no serious or
  critical violations; keyboard-only path through the transform form reaches submit.
- [ ] **Step 3: Run** against Compose (`BASE_URL=http://localhost:8090`) → pass. Save one screenshot per
  theme of the asset screen to `docs/assets/2c-asset-{light,dark}.png` for the README.
- [ ] **Step 4: Commit** `test(frontend): cover the demo slice end to end`

### Task 15: ADRs and docs

**Files:**
- Create: `docs/adr/0019-spa-same-origin-serving.md`, `0020-browser-auth-pkce-in-memory.md`,
  `0021-typed-api-client-from-openapi-snapshots.md`, `0022-supplier-directory.md`
- Modify: `docs/adr/0015-provenance-ledger-hash-chain.md` (oracle and verify count now closed),
  `docs/adr/README.md`, `README.md` (screens, how to run the frontend, screenshots, Behaviours worth
  knowing: tokens in memory → reload signs in again silently; snapshot refresh), `frontend/README.md`

- [ ] **Step 1: Write** each ADR in the repo's format (context, decision, alternatives from design §4,
  consequences). 0020 names the BFF as the phase-7 hardening path and why it was not chosen now.
- [ ] **Step 2: Update** the memory-tracked gaps: every 2c item in design §5.8 is closed or explicitly
  moved, with the commit that closed it listed in the PR description.
- [ ] **Step 3: Run** `./gradlew check` and `npm run lint && npm test` in `frontend/` once more → green.
- [ ] **Step 4: Commit** `docs: add ADRs 0019-0022 and document the screens`
