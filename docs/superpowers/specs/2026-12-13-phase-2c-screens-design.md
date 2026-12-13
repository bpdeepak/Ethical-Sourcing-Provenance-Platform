# Phase 2c — Screens for supplier and provenance: design

Date: 2026-12-13. Parent spec: `docs/superpowers/specs/2026-12-12-provenance-platform-rebuild-design.md`
(§5, §6.10, §10a "Frontend is built per slice"). Builds on phase 2a (PR #2, supplier service) and phase 2b
(PR #3, provenance service).

Items marked **(my call)** were decided by the designer, not the owner; the owner can overturn any of them.

## 1. Intent

2a and 2b built the supplier and provenance backends. 2c gives them their first real screens, so the
signature demo (parent spec §5, steps 2–3) can be shown in a browser: suppliers record cotton → yarn →
fabric → garment and hand batches to each other; an officer approves suppliers, verifies certificates,
traces the garment back to the cotton and checks that nobody rewrote the ledger.

Why it matters for this repo: it is a portfolio piece for backend + AI/ML interviews. The screens are what
an interviewer sees first, so they must look designed (not template), be honest about what the backend
knows, and make the two backend talking points visible: N→M lineage with quantities, and a hash chain
anyone can re-check.

## 2. Goals, non-goals, anti-goals

**Goals**
- New `frontend/` app (React 19, Vite, TypeScript, TanStack Router/Query/Table, Tailwind v4 + shadcn/ui),
  login with Keycloak through authorization code + PKCE, role-based shell for officer, supplier, auditor.
- Visual direction agreed through mockups **before** any React (owner decision, phase-2 decisions).
- Light and dark themes, both designed (owner).
- Screens listed in §5.4 for every supplier and provenance endpoint a person uses.
- Runs on Compose and kind like every other service; covered by unit/component tests and one browser
  E2E over the demo slice.
- The 2c gaps carried from 2a/2b (§5.8).

**Non-goals (later phases)**
- Lineage graph (React Flow), supply-chain map (MapLibre), public consumer journey page, design-system
  polish pass (phase 4). 2c shows the trace as a place-led list (§5.3).
- Compliance rules, alerts, audits, SSE notifications (phase 3). Auditor gets read-only supplier screens
  only.
- Yield / mass-balance judgement ("is 1,080 kg of yarn from 1,200 kg of cotton plausible?"): phase 3
  raises `RuleViolated`. 2c shows quantities in and out, never a verdict.
- Certificate AI extraction (phase 6); certificate file upload (no file store yet, see §5.8 note).
- Risk scores, SHAP, assistant (phases 5–6).

**Anti-goals (would be a failure even if it works)**
- Looks like a generated template: purple gradients, glows, emoji labels, uppercase tracked labels,
  equal-card bento grids, "AI-powered" or "blockchain verified" copy (unslop rules, §5.2).
- Shows data the backend does not have (product names, process types, yield verdicts) or hides
  redaction: a former holder must see the same gaps in the UI that the API gives them.
- "Chain intact" shown as a badge without the check behind it: the UI only says verified after a real
  `GET …/verify` call and says when it ran.
- Status carried by colour alone (fails in dark mode and for colour-blind users).
- Tokens stored in `localStorage`, or a write that can be double-submitted into two ledger events.

## 3. Constraints (inherited)

Stack from parent spec §6.10. Keycloak realm already has the public client `esp-spa` (PKCE S256,
redirects `http://localhost:5173/*` and `http://esp.localhost:8088/*`) and the `supplier_id` claim.
Gateway is the only API entry (`/api/suppliers/**`, `/api/provenance/**`), validates JWTs, and already has
CORS config. Every phase runs on Compose **and** kind (Envoy Gateway on host port 8088). Config only from
env. Conventional commits, PR into `main`, individual commits kept. npm (pnpm is not installed; no global
installs).

## 4. Approaches considered

Three choices shape how the app is built; all three are **(my call)**.

**4.1 Serving and origin**

| | Approach | Trade-off |
|---|---|---|
| **A** | **Same origin: static build in an nginx container; Envoy (kind) and the frontend's nginx (Compose) send `/api/*` to the gateway and everything else to the SPA; Vite's dev proxy does the same on 5173** | **Picked.** No CORS preflights in the real paths, one URL for the demo and the Cloudflare tunnel later, matches how SPAs are normally deployed behind an edge. |
| B | Separate origins (SPA on its own host, gateway answers CORS) | Works (CORS is configured), but every API call pays a preflight and the demo has two hosts to explain. |

**4.2 Login in the browser**

| | Approach | Trade-off |
|---|---|---|
| **A** | **`oidc-client-ts` + `react-oidc-context`, tokens in memory, silent renew through refresh token** | **Picked.** Standard OIDC, nothing Keycloak-specific in the app, the parent spec's PKCE flow as written. |
| B | `keycloak-js` adapter | Vendor-tied; same flow. |
| C | Backend-for-frontend (gateway holds tokens, browser gets a session cookie) | Strongest against token theft by XSS, but rewrites the gateway's auth model; worth an ADR mention as the hardening path (phase 7), not 2c. |

**4.3 API client**

| | Approach | Trade-off |
|---|---|---|
| **A** | **OpenAPI JSON snapshots committed under `frontend/openapi/`, written by a test in each service; types generated with `openapi-typescript`, calls through `openapi-fetch`, TanStack Query hooks written by hand per screen** | **Picked.** Types always match the backend; CI fails if a snapshot drifts; closes the 2a gap "api-docs need a token at the gateway" without making docs public. Hand-written hooks keep query keys and invalidation readable. |
| B | `orval` generating Query hooks | Less code, but generated hooks hide the cache keys we need to reason about after writes. |
| C | Fetch the docs through the gateway at build time with a token | Needs a running stack and a token to build the frontend. |

**4.4 Names and places in the screens**

Provenance stores supplier ids and site ids only, and a supplier user cannot list other suppliers
(`SupplierService.list` is officer/auditor only). The ship form needs a consignee picker and the trace
needs names and places.

| | Approach | Trade-off |
|---|---|---|
| **A** | **New supplier endpoint `GET /api/suppliers/directory` (any signed-in role): approved suppliers' id, name, country and sites (id, name, kind, lat/long); no trust score, status or contacts. The SPA joins names client-side** | **Picked.** Small, cacheable, one place that decides what one supplier may know about another. |
| B | Gateway BFF composes trace + names | Real BFF code in 2c for one screen; parent spec keeps BFF for pages that need two services, which the phase-4 public page will. |
| C | Provenance stores names | Copies supplier data into the ledger service; goes stale on rename. |

## 5. Design

### 5.1 Visual direction (owner picked "Field", unslop applied)

Owner picked option C ("Field") from three directions and asked for unslop rules and light + dark themes.
Research into TrusTrace, Retraced, Sourcemap, Provenance.org, Patagonia Footprint Chronicles, Arianee/EON
and Transparency-One (marketing copy only; no screenshots were reachable) fed these choices:

- **Product:** officers and suppliers record and check where each garment's materials came from, step by
  step, on a ledger that shows whether any record was changed.
- **Character:** grounded, exact, candid.
- **World:** fields, mills, shipping tags; place names everywhere.
- **Moments (the only places with rich colour):**
  1. *The journey*: trace as a place-led list; each transformation is one card showing inputs, the site
     and outputs with quantities ("1,200 kg cotton in → 1,080 kg yarn out"). None of the researched
     products show N→M with quantities; this is our edge.
  2. *The chain check*: "Checked 09:41 · 13 events, each linked to the one before" with a Re-verify
     button; on failure it names the first broken event and what did not match.
- **Signature:** a thin ruled strip, one segment per ledger event, next to every asset; a broken link is a
  visible gap (reads without colour, in both themes).
- **Adopted from research:** three-state verification with a reason (Retraced: Valid / Needs review /
  Does not match); evidence levels on certificates (Provenance.org: verified vs submitted vs expired);
  candour about unknowns (Patagonia). **Avoided:** single opaque scores, "blockchain verified" badges,
  hairball graphs as the main trace view, colour-only status, alert-heavy first screens for suppliers.

### 5.2 Design tokens (unslop)

- Surfaces stay near-neutral (graphite ramp with a barely-there sage tint); green lives in the accent and
  the two moments. Light and dark ramps, three text roles, hairline borders at 6–10 % of text colour; dark
  theme gets depth from surface steps, not shadows.
- Accent: moss green, contrast ≥ 4.5:1 for text on it in both themes; darker shade when used as text.
  Semantic colours toned to the ramp; every status = icon + word + colour.
- Type: Figtree for the interface, Geist Mono for ids, hashes and quantities; self-hosted with
  `@fontsource` (no runtime font CDN) **(my call)**. Weights 400/500 (600 rare), sentence case, tabular
  figures, no uppercase tracked labels.
- 4 px spacing grid; nav rows 32–36; radii: controls 8–10, cards 12–16, nested radius = outer − padding.
- Icons: lucide, 16 px, stroke 1.5, text colour.
- Motion: one easing `cubic-bezier(0.22, 1, 0.36, 1)`, 120–180 ms feedback; no looping animation except a
  real in-flight state.
- Theme: follows the OS by default, manual toggle remembered in `localStorage` (only the theme, never
  tokens); implemented as CSS variables that shadcn/ui components read.
- Tokens live in one file and are the same ones the mockups use, so the mockups are the spec.

### 5.3 How the trace and chain are shown

- **Trace back** (any role that can see the asset): list from the asset to its roots, grouped by depth;
  each step leads with the place (site name, supplier name), then the event and date; TRANSFORM steps
  render as the merge card. Diamond DAGs (one input used twice) show the shared asset once and a
  "also used in step N" link, not duplicated rows.
- **Trace forward** ("impact"): officer only (API rule); same list downwards.
- **Redaction:** where the API returns null holder/site/hash for a former holder, the step reads "Not
  visible to you" in muted text; the UI never fills it from the directory.
- **Chain check**: runs `GET …/verify` on open and on Re-verify; shows result, event count, time; while
  running shows a determinate "checking" state, not a spinner forever; on 422/503 shows the API's problem
  detail and a retry.
- **Graph too large** (422 `graph-too-large`): says so with the node limit and offers forward/back from a
  nearer asset; never a partial list.

### 5.4 Screens

Shell: left sidebar (role-specific nav), top bar with theme toggle and signed-in user, breadcrumbs. Routes
guarded by role from the token; a role without a screen for a route gets a plain 403 page.

| Role | Screen | Backend |
|---|---|---|
| Officer | Suppliers list (status filter, search, paging; TanStack Table) | `GET /api/suppliers` |
| Officer | Register supplier | `POST /api/suppliers` |
| Officer | Supplier detail: profile, sites, certificates, trust history; approve / reject / ban / reinstate with reason | supplier endpoints, `…/trust-score/history` |
| Officer | Certificate review: verify / reject with reason | `…/certificates/{id}/verify|reject` |
| Officer | Assets list (all), asset detail with trace back + forward + chain check | provenance queries |
| Auditor | Suppliers list and detail, read-only | same GETs |
| Supplier | My profile and sites (edit, add, remove) | `/me`, profile, sites |
| Supplier | My certificates (submit, see status and reason) | certificates |
| Supplier | My assets: held and incoming (consigned to me) | `GET /api/provenance/assets` |
| Supplier | Record harvest (CREATE) | `POST /assets` |
| Supplier | Record transformation (pick held inputs, site, up to 5 outputs) with live merge-card preview | `POST /transformations` |
| Supplier | Ship (consignee from directory, site), cancel shipment with reason | shipments |
| Supplier | Receive an incoming batch (site) | receipt |
| Supplier | Asset detail with trace back + chain check (redacted as the API returns it) | provenance queries |

Every write: a `requestId` (UUID v4) created when the form opens and reused on retry, so a double click or
a retry after a timeout replays instead of duplicating (matches 2b idempotency); the submit button
disables while in flight. Problem-detail errors (400/404/409/422/503) render inline with the API's
`detail`; 422 eligibility reasons list each reason; 503 `Retry-After` shows "Compliance check
unavailable, try again in 5 s" and keeps the form.

### 5.5 Mockups first

Before any React: static HTML mockups (served by the brainstorm companion, kept in `docs/design/mockups/`
once approved) of (1) officer asset detail with trace + chain check, (2) supplier record transformation,
(3) officer suppliers list, (4) supplier detail with certificates — each in light and dark, with seed-shaped
data (short UUID prefixes, material codes, real site names from the seed). Owner approves the set; the
tokens from §5.2 are frozen from them. Then the React work starts.

### 5.6 Platform wiring

- `frontend/` at repo root: Vite + React + TS, ESLint + Prettier, Vitest + Testing Library + MSW, Playwright.
- Image: multi-stage Dockerfile (Node build → nginx-unprivileged serving `dist/`, SPA fallback,
  `/api/` proxied to the gateway in Compose); runtime config (Keycloak URL, client id) from env through a
  generated `config.js`, so one image serves Compose and kind **(my call)**.
- Compose: `frontend` service in `compose.services.yaml`; kind: Deployment + Service in the umbrella chart,
  HTTPRoute `/` → frontend, `/api` stays → gateway; Tilt resource with live update of `dist/`.
- Keycloak: add Compose's frontend origin to `esp-spa` redirects if it differs from the existing two.
- Seed: unchanged chain; the demo users already exist (officer, SUP-001..004).
- CI: a `frontend` job (lint, type-check, unit, build, snapshot-drift check); the Compose E2E job runs the
  Playwright spec after the existing smoke.
- ADRs: 0019 SPA serving and same-origin routing; 0020 browser auth (PKCE, in-memory tokens, BFF as the
  hardening path); 0021 typed API client from committed OpenAPI snapshots; 0022 supplier directory for
  cross-supplier names.

### 5.7 Testing

- Component tests (Vitest + Testing Library + MSW): merge card arithmetic and rendering, redaction
  rendering, chain-check states (ok / broken / 503), form idempotency (same `requestId` on retry), role
  guards, theme toggle.
- Backend tests for the directory endpoint (roles, only approved suppliers, no private fields) and the
  §5.8 fixes.
- Playwright E2E on Compose: supplier records the chain and ships, the next supplier receives, the officer
  opens the garment, traces back to cotton and sees the chain verified; runs in both themes for one
  screenshot each (README).
- Accessibility check (axe in Playwright) on the four mockup screens; keyboard path through the
  transformation form.

### 5.8 Gaps carried into 2c (from project memory)

- **2a:** api-docs need a token at the gateway → closed by committed OpenAPI snapshots (§4.3).
- **2b:**
  - writes on an asset the caller cannot see answer 409 → answer 404 like reads (closes the existence oracle);
  - verify shows a former holder the event count → hide it for former holders;
  - verify's touching/load/checkHeads timeouts give 500 → map to 503 with `Retry-After`;
  - statement timeout maps to 422 `graph-too-large` → 503 `trace-timeout` (graph-too-large stays for the
    node cap);
  - TRANSFORM duplicates ~35 lines of `record()` → refactor;
  - gateway has no provenance upstream-down 503 test → add;
  - seed `jq -r` can yield "null" ids → fail fast;
  - add an index for the supplier list `consigned_to` OR query.
- ADR 0015 updated for the oracle and verify changes.
- **Note:** certificate submit stays metadata-only (standard, number, issuer, materials, valid from/to) as 2a built it; the
  file upload comes with the object store decision (phase 6).

### 5.9 Clarifications (builder-check answers; all are design calls the owner can override)

- **Trace carries what the screen needs (my call).** Today `LineageGraph` has nodes (id, material,
  quantity, unit, holder, status, depth) and edges (parent, child, eventId) only; site, event type and time
  live in per-asset detail. Fetching every node's detail would be N+1 calls per trace. 2c extends the trace
  response instead: each edge's event gains `type`, `siteId` and `recordedAt`; each node gains its creating
  event's `siteId` and `recordedAt`. The same former-holder redaction as the trace root applies (redacted
  fields come back null). Backend tests cover the new fields and their redaction.
- **Compose origin (my call).** Compose runs the production-like nginx frontend container on
  `http://localhost:${FRONTEND_HOST_PORT:-8090}`; Vite dev on 5173 stays for the inner loop. Both proxy
  `/api/` to the gateway. `esp-spa` gains `http://localhost:8090/*` (redirect) and the origin (web
  origins). Keycloak is always its own origin (`localhost:8180` on Compose, `auth.esp.localhost:8088` on
  kind); `webOrigins` covers its token endpoint, and `config.js` carries the issuer per environment.
  Playwright's base URL is the Compose frontend.
- **Order inside the one 2c PR (my call).** 2c stays one PR (owner's three-PR split for phase 2). Order:
  (1) mockups and the owner's approval of them; (2) backend: §5.8 fixes, trace extension, directory,
  OpenAPI snapshots, each its own commit; (3) frontend scaffold, auth, shell, themes; (4) screens;
  (5) wiring, E2E, ADRs, README. Backend goes before screens so the generated types are final; the mockup
  gate goes first because it can change what the screens need.
- **Auditor.** Directory is open to every signed-in role, auditors included. Auditor lands on the
  suppliers list; nav shows Suppliers only. No provenance screens (the API returns 403 to auditors).
- **Supplier state rules** come from the API: buttons show for the transitions the current status allows
  (mirroring `Supplier`'s state machine), each with the reason field the endpoint requires; a 409 from a
  race renders inline.
- **Outputs:** the form allows up to 5 distinct output **materials** (domain rule
  `MAX_OUTPUT_MATERIALS` in `AssetCommands`); output rows themselves follow the API's 20 limit.
- **Directory coverage (my call):** lists suppliers that are approved or banned (so historic trace steps
  keep their names), without status. Pending/rejected suppliers are left out. Where a name cannot be
  resolved the UI shows the supplier id in mono, never a blank.
- **Officer assets list:** filters for status and material plus paging (the API's `holder` filter is used
  from supplier detail: "assets held by this supplier").

## 6. Left to the builder

Folder layout inside `frontend/src`; component split; exact query keys; table column sets; nginx config
details; exact Playwright selectors; whether the theme toggle is a menu or a button; ESLint rule set;
how the OpenAPI snapshot test is wired (Spring test writing JSON vs springdoc Gradle plugin), as long as
CI fails on drift.
