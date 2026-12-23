# Phase 3c — Compliance and Notification Screens Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** officers, auditors and suppliers can do everything phase 3 built from the browser: work alerts, set rules, run audits, read the action log, and see notifications arrive live.

**Architecture:** New feature folders in the existing React app, on the types generated from the committed OpenAPI snapshots. One browser tab holds the live stream and passes its events to the others; every event only marks cached queries as stale, so the REST APIs stay the single source of truth. Three small backend additions give the screens data they cannot get today.

**Tech Stack:** as 2c (React 19, TanStack Router/Query, Tailwind v4, openapi-fetch, Vitest + MSW, Playwright + axe), plus `eventsource-parser` 4.1.3, the Web Locks API and `BroadcastChannel`. Backend: Java 25, Spring Boot 4.2, `JdbcClient`.

**Spec:** the Design section below, plus `docs/superpowers/specs/2026-12-13-phase-2c-screens-design.md` (§5.1–5.4, visual rules), `docs/superpowers/specs/2026-12-14-phase-3a-compliance-design.md` (§5.2–5.4, §5.8) and `docs/superpowers/plans/2026-12-22-phase-3b-notifications.md` (Design).

**In short:** 13 tasks: mockups, 3 small backend changes, 7 for the app, 1 browser proof, 1 docs.

## Design

### Already decided
- Mockups come before screens. The "Field" direction and tokens approved in 2c are reused unchanged, so the new mockups are recorded in the repo but do not stop the build.
- All three roles get notifications. Email is on/off per user; officers also set a minimum severity.
- Officers build rules from the fixed catalogue.

### Screens

| Route | Who | What |
|---|---|---|
| `/alerts`, `/alerts/$alertId` | officer | List by status, severity, supplier. Detail: why it was raised, affected batches, acknowledge / resolve / dismiss, history |
| `/rules` | officer | List, create, edit, enable or disable; the parameter form comes from `paramsSchema` |
| `/audits`, `/audits/$auditId` | all three | The API scopes the list per role. Officer schedules and cancels; assigned auditor starts, records findings, closes; supplier reads, findings only once closed |
| `/notifications` | all three | Inbox, unread filter, mark read, email settings |
| `/actions` | officer | Action log with names, filter by action and subject |
| top bar | all three | Bell with unread count; a short message when something arrives |
| `/suppliers/$supplierId` | officer, auditor | Added: links to that supplier's alerts and audits, "Schedule audit", batches it made, history |

### My calls, open to overrule
1. **One stream per browser, not per tab.** Each tab asks for the Web Lock `esp-stream:<userId>`; the holder opens the stream and rebroadcasts events. When it closes, the browser hands the lock to the next tab. Rejected: a SharedWorker (no access to the in-memory token) and a library (this is about 40 lines).
2. **Events only invalidate queries.** No notification data is written into the cache from the stream, so a missed or duplicated event cannot show wrong data.
3. **`eventsource-parser` for the wire format.** `EventSource` cannot send a bearer token, and splitting SSE by hand goes wrong at chunk boundaries. It has no dependencies.
4. **A silent connection is treated as dead after 45 s** (three missed heartbeats). After a laptop sleeps, a broken connection can otherwise look open.
5. **Reconnecting is invisible.** 429 waits for `Retry-After`; other failures back off from 1 s to 30 s with jitter. The user never sees an error for the stream, because the inbox still loads by itself.
6. **Names in the action log are resolved when it is read,** by the notification service from Keycloak, cached 10 min. If Keycloak is down the log still loads and shows ids. The stored log keeps ids only (ADR 0029).
7. **Impact goes from the alert to the batches.** Yield violations now record the output batch ids, and the asset list gains a "made by" filter. Each batch already has a forward trace. A single graph for a whole supplier is left to phase 4.
8. **Auditors land on `/audits`** instead of the supplier list. Officers still land on suppliers.
9. **The bell is a link to the inbox,** not a drop-down: one list to build, and it works the same by keyboard and on small screens.
10. **"Mark all as read" sends the newest `createdAt` on screen,** not the browser's clock, so nothing unseen is marked.
11. **Suppliers do not see the auditor's id** on the screen. The API still returns it.

### What the research found
- Holding a Web Lock that another tab is waiting for exempts a page from Chrome's background freezing, so the tab holding the stream keeps running when it is hidden and other tabs are open. A single hidden tab may freeze; it catches up through `sync`.
- Web Locks need a secure context. `localhost` and `*.localhost` count as one, and the app already depends on that for `crypto.randomUUID`.
- `holder` on the asset list means the *current* holder. Yarn a mill made and sold is not listed under the mill, so an officer cannot find affected goods today.
- `YIELD_EXCEEDED` evidence has totals but no batch ids, so the alert cannot link to what caused it.
- `AuditResponse` has no finding count in lists, and `findings` is null for a supplier until the audit closes. The screens must say so, not show "0 findings".

## Global Constraints

- Branch `feat/phase-3c-screens` from `main` (ff1db23). The owner opens and merges the PR. Individual conventional commits, subject ≤ 72 chars, no AI attribution anywhere. `HANDOFF.md` stays untracked.
- npm only, exact versions. The only new dependency is `eventsource-parser` 4.1.3. Check context7 before using it, and for Web Locks, TanStack Router search params and MSW streaming responses.
- Visual rules of 2c apply: tokens from `src/styles/tokens.css` only, Figtree 400/500, Geist Mono for ids and quantities, sentence case, lucide 16 px stroke 1.5, every status and severity = icon + word + colour, no gradients, glows, emoji, uppercase labels or exclamation marks.
- Reuse `button`, `cardClass`, `inputClass`, `Dialog`, `Field`, `ProblemNotice`, `StatusBadge`, `useDirectory`, `formatWhen`, `formatDate`. Do not restyle existing screens.
- List filters and page live in the URL as typed search params, as `/assets` does.
- Submit buttons are disabled while in flight. Problem details show inline with `ProblemNotice`; the form keeps its input. A 409 offers a reload.
- Alert and rule writes send the `version` that was loaded.
- API text (titles, descriptions, evidence) renders as text, never as HTML. A link inside evidence is shown as text.
- Generated `src/api/*.d.ts` are never edited by hand. Snapshots are refreshed with `-Desp.openapi.update=true`.
- The access token never appears in a URL, a log, web storage or a `BroadcastChannel` message.
- `cd frontend && npm run lint && npm run typecheck && npm test && npm run build` passes after every frontend task.
- Agents may not read `.env*` files. Never touch containers, Compose projects or clusters they did not start.
- Comments are one line and say why.

## Review Focus

1. **The tab holding the stream is closed:** another open tab takes over and still gets the next notification. Task 6, `liveStream.test.ts` `nextTabTakesOver`; Task 12, two-tab check.
2. **Two officers act on one alert:** the second sees that it changed and can reload, and their note is not lost. Task 8, `staleVersionKeepsNote`.
3. **An auditor closes an audit with a critical finding:** "Passed" cannot be chosen and the screen says why. Task 10, `criticalFindingBlocksPassed`.
4. **Keycloak is down when the action log is opened:** the log still loads, with ids for names. Task 3, `listsIdsWhenKeycloakIsDown`.
5. **A notification points at something the reader can no longer open:** it is still marked read and the page says not found. Task 7, `missingSubjectStillMarksRead`.

---

### Task 1: Mockups

**Files:**
- Create: `docs/design/mockups/{officer-alert,officer-rules,auditor-audit,notifications}.html`
- Modify: `docs/design/mockups/mockup.css` (additions only)

**Interfaces:**
- Produces: the layout reference for Tasks 5–11.

- [ ] **Step 1: Build** the four pages from the structure of `officer-supplier-detail.html` (same head, sidebar, top bar, `tokens.css`), with seed-shaped data (SUP-002 Deccan Spinning Mill, COTTON to YARN, Alex Auditor):
  - `officer-alert`: a yield alert, open. Severity and status, one sentence saying what happened with quantities, affected batches as links, action buttons, history with names.
  - `officer-rules`: the four seeded rules, one disabled, and the edit dialog open.
  - `auditor-audit`: in progress, two findings (critical, major), the add-finding form, the close section with "Passed" unavailable and the reason.
  - `notifications`: a supplier's inbox with read and unread rows, the bell showing 2, the arrival message, the email settings.
- [ ] **Step 2: Verify** each in light and dark at 1280 px with Playwright screenshots saved to the plan's workspace: no overflow, no colour-only status, text contrast ≥ 4.5:1.
- [ ] **Step 3: Commit** `docs(design): add mockups for the compliance screens`.

### Task 2: Find the batches behind an alert

**Files:**
- Modify: `services/provenance/.../asset/AssetQueries.java`, `asset/web/AssetQueryController.java`, `services/compliance/.../rules/types/YieldExceeded.java`, `frontend/openapi/provenance.json` (regenerated)
- Test: `AssetQueriesIT`, the existing `YieldExceeded` unit test

**Interfaces:**
- Produces:
  - `GET /api/provenance/assets?madeBy=SUP-002` — assets whose CREATE event, or TRANSFORM event with role `OUTPUT`, has that actor. Combines with the other filters. Ignored for non-officers, as `holder` is.
  - `YIELD_EXCEEDED` evidence gains `outputAssetIds`, an array of uuid strings.

- [ ] **Step 1: Failing tests** — `listsWhatASupplierMadeAfterItWasSold`: SUP-A harvests and transforms, ships to SUP-B, B receives; `madeBy=SUP-A` returns the harvest and the output, `madeBy=SUP-B` returns neither. `madeBy` with `status=CONSUMED` narrows. A supplier passing `madeBy` gets its normal list. Yield test: evidence holds exactly the output ids.
- [ ] **Step 2:** Run `./gradlew :services:provenance:test --tests '*AssetQueriesIT' :services:compliance:test --tests '*Yield*'`. Expected: FAIL.
- [ ] **Step 3: Implement** with an `id IN (SELECT …)` over `ledger_event` and `ledger_event_asset`. No migration: `UNIQUE (actor_supplier_id, request_id)` and the join table's primary key already serve it. Refresh the snapshot.
- [ ] **Step 4:** Run `./gradlew :services:provenance:check :services:compliance:check`. Expected: PASS.
- [ ] **Step 5:** Commit `feat(provenance): list the batches a supplier made` and `feat(compliance): name the batches in a yield violation`.

### Task 3: Names in the action log

**Files:**
- Create: `services/notification/.../directory/UserNames.java`
- Modify: `KeycloakUsersClient.java` (first and last name, username), `actions/web/{ActionResponse,ActionController}.java`, `frontend/openapi/notification.json` (regenerated)
- Test: `UserNamesTest`, `ActionLogIT`

**Interfaces:**
- Produces: `Map<String, String> UserNames.of(Collection<String> userIds)`, holding only the ids it could resolve; `ActionResponse` gains `@Nullable String actorName`.

- [ ] **Step 1: Failing tests** — `ActionLogIT`: an entry by the demo officer has `actorName` "Olivia Officer"; actor `system` and an unknown id give null. `UserNamesTest` with a stubbed client: `listsIdsWhenKeycloakIsDown` (returns an empty map, and stops after the first failure instead of trying every id); a second call within 10 min makes no request; a user without a first or last name gives the username; a 404 is remembered, an outage is not.
- [ ] **Step 2:** Run `./gradlew :services:notification:test --tests '*ActionLog*' --tests '*UserNames*'`. Expected: FAIL.
- [ ] **Step 3: Implement.** One lookup per distinct id on the page, outside any database transaction. Log a failure once per call, without names. Never look up `system`.
- [ ] **Step 4:** Run `./gradlew :services:notification:check`. Expected: PASS.
- [ ] **Step 5:** Commit `feat(notification): show names in the action log`.

### Task 4: Close the 3b gaps

**Files:**
- Modify: `services/supplier/.../ComplianceEventsListener.java`
- Test: `ComplianceEventsKafkaIT`, `SupplierEventsKafkaIT`, `ActionLogIT`

- [ ] **Step 1: Failing test** — `ComplianceEventsKafkaIT`: a record with a null value reaches `compliance.events.v1.supplier-service-dlt` without passing through a retry topic, and the next event is processed.
- [ ] **Step 2: Implement** the null check the way the compliance and notification listeners do it.
- [ ] **Step 3: Tighten tests** — `SupplierEventsKafkaIT` asserts which record types arrive, not only that there are four. `ActionLogIT`: the ignored event uses its own key; a redelivery with the same event id leaves one row and no dead letter; an entry with a supplier id and two roles comes back complete, `recordedAt` included; a `service` token gets 403.
- [ ] **Step 4:** Run `./gradlew :services:supplier:test --tests '*KafkaIT' :services:notification:test --tests '*ActionLog*'`. Expected: PASS.
- [ ] **Step 5:** Commit `fix(supplier): dead-letter an empty event at once` and `test: tighten the event and action log checks`.

### Task 5: Shared pieces for the new screens

**Files:**
- Create: `src/ui/{SeverityBadge,ListPager,FilterTabs}.tsx`, `src/api/{compliance,notification}.d.ts` (generated), `src/test/complianceFixtures.ts`
- Modify: `package.json` (`gen:api` covers all four snapshots), `src/api/client.ts`, `src/auth/{roles,useSession}.ts`, `src/ui/StatusBadge.tsx`
- Test: `SeverityBadge.test.tsx`, `StatusBadge.test.tsx`, `useSession.test.tsx`

**Interfaces:**
- Consumes: Tasks 2 and 3's snapshots.
- Produces:
  - `complianceApi`, `notificationApi` clients
  - `SessionUser` gains `id: string` (token `sub`)
  - `SeverityBadge({ severity })` for `LOW|MEDIUM|HIGH|CRITICAL` and `MINOR|MAJOR|CRITICAL`
  - `StatusBadge` words: Open, Acknowledged, Resolved, Dismissed, Scheduled, In progress, Closed, Cancelled, Passed, Failed
  - `ListPager({ page, size, total, onPage })`, `FilterTabs<T>({ label, options, value, onChange })`
  - Fixtures `alert(over)`, `rule(over)`, `ruleTypes`, `audit(over)`, `notification(over)`, `action(over)`, `paged(content, total?)`

- [ ] **Step 1: Failing tests** — each severity and new status renders its own icon and word; `useSession` exposes the `sub`.
- [ ] **Step 2:** Run `npm test`. Expected: FAIL.
- [ ] **Step 3: Implement.** Take the pager and tabs markup from `SuppliersPage`; leave that page as it is.
- [ ] **Step 4:** Run the full frontend check. Expected: PASS, and `git diff --exit-code src/api` is clean after `npm run gen:api`.
- [ ] **Step 5:** Commit `feat(frontend): add compliance and notification api clients`.

### Task 6: Live stream shared between tabs

**Files:**
- Create: `src/features/live/{readStream,liveStream,LiveUpdates}.ts(x)`
- Modify: `package.json`, `src/app/Shell.tsx`
- Test: `readStream.test.ts`, `liveStream.test.ts`, `LiveUpdates.test.tsx`

**Interfaces:**
- Consumes: `notificationApi` types, `SessionUser.id`.
- Produces:
  - `type LiveEvent = { type: "sync"; unread: number } | { type: "notification"; notification: NotificationResponse } | { type: "read" }` — written by hand, since OpenAPI describes the stream as `SseEmitter`
  - `readStream(opts: { url; token; signal; idleMs; onEvent }): Promise<void>` — resolves when the server ends the stream, rejects with `ApiProblem` on a non-200 answer
  - `startLiveStream(opts: { userId; token: () => string | undefined; onEvent }): () => void` — the returned function stops it
  - `LiveUpdates` — mounted once in `Shell`; `useLiveEvent(handler)` for the arrival message; `announceRead()`, which tells the other tabs
  - Query keys other tasks must use: `["notifications", …]`, `["unread"]`, `["alerts", …]`, `["alert", id]`, `["audits", …]`, `["audit", id]`

- [ ] **Step 1: Failing tests**
  - `readStream`: an event split across chunks arrives once; comments produce no event; an unknown event name or malformed JSON is skipped and the stream goes on; no bytes for `idleMs` aborts; the token is sent as a header and is not in the URL.
  - `liveStream`, with a small in-memory fake of `navigator.locks`: two instances open one stream and both receive events; `nextTabTakesOver`; 429 with `Retry-After: 30` waits 30 s; other failures wait 1, 2, 4 … 30 s; a normal end reconnects after about 1 s with the token current at that moment; 403 stops for good; stopping releases the lock and aborts the request.
  - `LiveUpdates`: `sync` refreshes `["notifications"]` and `["unread"]`; `ALERT_RAISED` also `["alerts"]`; `AUDIT_*` also `["audits"]` and that `["audit", id]`; `SUPPLIER_BANNED` also `["me"]`; signing out stops the stream.
- [ ] **Step 2:** Run `npm test -- live`. Expected: FAIL.
- [ ] **Step 3: Implement.** The stream uses plain `fetch` with `cache: "no-store"`, not the openapi client. Channel and lock are both named `esp-stream:<userId>`. A tab handles its own events directly, because `BroadcastChannel` does not deliver to the sender.
- [ ] **Step 4:** Run the full frontend check. Expected: PASS.
- [ ] **Step 5:** Commit `feat(frontend): share one live stream between tabs`.

### Task 7: Bell, inbox and email settings

**Files:**
- Create: `src/features/notifications/{queries,NotificationsPage,NotificationBell,ArrivalMessage,EmailSettings,subjectLink}.ts(x)`, `src/routes/_app/notifications/index.tsx`
- Modify: `src/app/{Shell,nav}.ts(x)`
- Test: one test file per component

**Interfaces:**
- Consumes: Task 6.
- Produces: `subjectLink(notification, roles)`: `ALERT` → `/alerts/$alertId`; `AUDIT` → `/audits/$auditId`; `SUPPLIER` → `/my/profile`; `CERTIFICATE` → `/my/certificates`; anything else null. Until Tasks 8 and 10 add the first two routes it returns null for them; those tasks extend it.

- [ ] **Step 1: Failing tests** — the bell's accessible name is "Notifications, 2 unread" and "Notifications" at zero, and shows "99+" above 99. Opening a row marks it read and navigates. `missingSubjectStillMarksRead`. "Mark all as read" sends the newest `createdAt` on the page and shows only on page 1. The arrival message appears once in a `role="status"` region, disappears after 6 s, pauses while hovered or focused and can be dismissed; hidden tabs do not show it. An officer sees the severity choice, others do not and send `minSeverity: null`. A failed save keeps the form's values.
- [ ] **Step 2:** Run `npm test -- notifications`. Expected: FAIL.
- [ ] **Step 3: Implement** after the `notifications` mockup. After any read action call `announceRead()`.
- [ ] **Step 4:** Run the full frontend check. Expected: PASS.
- [ ] **Step 5:** Commit `feat(frontend): add the notification inbox and bell`.

### Task 8: Alerts

**Files:**
- Create: `src/features/alerts/{queries,AlertsPage,AlertDetailPage,AlertActions,Evidence}.ts(x)`, `src/features/actions/{queries,ActionHistory,actionLabel}.ts(x)`, `src/routes/_app/alerts/{route,index,$alertId}.tsx`
- Modify: `nav.ts`, `subjectLink.ts`, `src/features/assets/{AssetsPage.tsx,queries.ts}` and its route (`madeBy` filter)
- Test: one test file per page, `Evidence.test.tsx`, `ActionHistory.test.tsx`, `AssetsPage.test.tsx`

**Interfaces:**
- Produces: `ActionHistory({ subjectType, subjectId })` (officer only, refetches every 5 s while shown, because entries arrive through Kafka a moment after the action); `actionLabel(action: string): string`; `/assets?madeBy=SUP-002`; `/alerts?supplierId=SUP-002`.

- [ ] **Step 1: Failing tests** — the list opens on status Open, and every filter is in the URL. Evidence per rule type reads as a sentence with units; unknown keys fall back to a plain list. Yield evidence links each `outputAssetIds` entry to `/assets/$assetId`; evidence without the field (older alerts) shows no link and no error. Alerts for a ban or a low trust score link to `/assets?madeBy=`. Open offers acknowledge, resolve, dismiss; acknowledged offers resolve, dismiss; finished ones offer nothing and show the note. `staleVersionKeepsNote`: a 409 keeps the typed note, and reloading picks up the new version. History shows names, or the first 8 characters of the id when there is none, or "System". An auditor opening `/alerts` gets the 403 page.
- [ ] **Step 2:** Run `npm test -- alerts actions assets`. Expected: FAIL.
- [ ] **Step 3: Implement** after the `officer-alert` mockup.
- [ ] **Step 4:** Run the full frontend check. Expected: PASS.
- [ ] **Step 5:** Commit `feat(frontend): let officers work alerts`.

### Task 9: Rules

**Files:**
- Create: `src/features/rules/{queries,RulesPage,RuleDialog,ParamFields}.ts(x)`, `src/routes/_app/rules/index.tsx`
- Modify: `nav.ts`
- Test: `RulesPage.test.tsx`, `RuleDialog.test.tsx`

- [ ] **Step 1: Failing tests** — choosing a type builds number fields from its `paramsSchema` with minimum, maximum and default; `SUPPLIER_BANNED` shows no fields; an out-of-range or empty required value blocks submit with a message; params are sent as numbers. Editing cannot change the type and sends `version`. Enable and disable keep name, severity and params. A parameter of an unsupported schema type says it cannot be edited here and blocks saving, instead of dropping it. A 409 keeps the form.
- [ ] **Step 2:** Run `npm test -- rules`. Expected: FAIL.
- [ ] **Step 3: Implement** after the `officer-rules` mockup. The dialog says that changes apply to new events only, and whether a violation lowers the trust score (`affectsTrust`).
- [ ] **Step 4:** Run the full frontend check. Expected: PASS.
- [ ] **Step 5:** Commit `feat(frontend): let officers manage rules`.

### Task 10: Audits for all three roles

**Files:**
- Create: `src/features/audits/{queries,AuditsPage,AuditDetailPage,ScheduleAuditDialog,Findings,CloseAudit}.ts(x)`, `src/routes/_app/audits/{route,index,$auditId}.tsx`
- Modify: `nav.ts` ("Audits" for officers, "My audits" for the others), `subjectLink.ts`, `src/auth/roles.ts` (auditor lands on `/audits`), `src/app/Shell.test.tsx`
- Test: one test file per component

**Interfaces:**
- Produces: `ScheduleAuditDialog({ supplierId?, onClose })`; `/audits?supplierId=SUP-002`.

- [ ] **Step 1: Failing tests**
  - Schedule: suppliers and sites come from the directory, auditors from `/auditors`; a fixed `supplierId` hides the supplier picker; the standard is checked against `^[A-Z][A-Z0-9_]{1,31}$` after upper-casing; no auditors, or a 503 from that call, says so and offers a retry; a 422 shows inline.
  - Officer detail: cancel with a reason (1–500 characters) while scheduled or in progress; no auditor buttons; history shown.
  - Auditor detail: start, add and remove findings, close. `criticalFindingBlocksPassed`. Closing asks for confirmation, saying it is final and that a failed audit lowers the trust score and can ban the supplier. At 50 findings the form is replaced by a message.
  - Supplier detail: while open, "Findings are shown once the audit is closed", never a count of zero; no auditor id; a cancelled audit shows the reason.
  - A 409 because the audit moved on reloads it and says what changed.
  - A user who is only an auditor lands on `/audits`; an officer who is also an auditor still lands on `/suppliers`.
- [ ] **Step 2:** Run `npm test -- audits Shell`. Expected: FAIL.
- [ ] **Step 3: Implement** after the `auditor-audit` mockup. Buttons follow role, status and, for auditors, `auditorId === user.id`.
- [ ] **Step 4:** Run the full frontend check. Expected: PASS.
- [ ] **Step 5:** Commit `feat(frontend): schedule and carry out audits`.

### Task 11: Action log and supplier page links

**Files:**
- Create: `src/features/actions/ActionsPage.tsx`, `src/routes/_app/actions/index.tsx`
- Modify: `nav.ts`, `src/features/suppliers/SupplierDetailPage.tsx`
- Test: `ActionsPage.test.tsx`, `SupplierDetailPage.test.tsx`

- [ ] **Step 1: Failing tests** — each row shows time, name, role, a readable action and a link to its subject where a page exists (`SUPPLIER`, `ALERT`, `AUDIT`); an unknown action code is shown as it is. Filters for action, subject type and actor are in the URL; clicking a name filters by that person. On the supplier page an officer gets links to its alerts and audits, "Batches this supplier made", "Schedule audit" (not for rejected suppliers) and the history; an auditor gets only the audits link.
- [ ] **Step 2:** Run `npm test -- actions suppliers`. Expected: FAIL.
- [ ] **Step 3: Implement.**
- [ ] **Step 4:** Run the full frontend check. Expected: PASS.
- [ ] **Step 5:** Commit `feat(frontend): show who did what`.

### Task 12: Prove it in a real browser

**Files:**
- Create: `frontend/e2e/audit-failure.spec.ts`
- Modify: `frontend/e2e/{login,a11y.spec}.ts`, `docs/assets/` (two screenshots)

**Interfaces:**
- Consumes: the seeded users, including `auditor@demo.esp`, and the seeded open LABOUR audit of SUP-002, which the tests read but never change.

- [ ] **Step 1: Write `audit-failure.spec.ts`** on a supplier it registers itself, so it can run again and leaves the demo data alone:
  - The officer registers and approves the supplier and schedules an audit.
  - The auditor sees it arrive without a reload, starts it, adds one CRITICAL and one MAJOR finding and closes it as failed.
  - The officer's open page shows the new alerts without a reload; the supplier is banned; the officer acknowledges and resolves an alert, and its history shows "Olivia Officer".
  - Two tabs in one browser context open one stream between them; after the first closes, the second still receives the next notification.
  - The spinning mill's user sees the seeded audit without findings.
- [ ] **Step 2: Extend `a11y.spec.ts`** in both themes: alert detail, rules with the dialog open, the auditor's audit, the inbox. Save alert-detail screenshots as `3c-alert-{light,dark}.png` with `SAVE_SCREENSHOTS`.
- [ ] **Step 3: Verify** on a fresh isolated Compose stack (`HANDOFF.md`, Gotchas): `make seed`, `make smoke`, then `npx playwright test` twice. Expected: everything passes both times. Then check by hand that a stream stays open for 2 min through the frontend port. Remove only that stack.
- [ ] **Step 4: Commit** `test(e2e): prove the audit-failure flow in the browser`.

### Task 13: ADRs and docs

**Files:**
- Create: `docs/adr/0030-one-live-stream-per-browser.md`, `docs/adr/0031-names-resolved-on-read.md`
- Modify: `docs/adr/{README,0028-live-updates-over-sse}.md`, `README.md`, `frontend/README.md`, `docs/architecture/overview.md`

- [ ] **Step 1: Write.** 0030: Web Locks and `BroadcastChannel` or SharedWorker or one stream per tab, invalidation instead of cache writes, the idle limit, back-off, freezing. 0031: resolve on read or store names or resolve in the browser, the cache, what happens during an outage. 0028: point its "left to the client" items at 0030. README: the new screens per role, the audit-failure walkthrough, a screenshot.
- [ ] **Step 2: Verify** links resolve; `./gradlew check`, the frontend check and `make chart-check` pass; record the times.
- [ ] **Step 3: Commit** `docs: add ADRs 0030-0031 and document the new screens`.

## Known limits after 3c

- Affected goods are found batch by batch. One view of everything downstream of a supplier belongs to phase 4's graph.
- An open form is not updated live. A clash shows as a 409 with a reload.
- A client that stops reading still holds its stream slot for up to about 60 s, and a very large trace can time out right after a bulk load. Both stay with phase 7.
- Yield reference values have an API but no screen.
- kind is verified only by CI, because of this machine's inotify limit.

## Sources

- [MDN: Web Locks API](https://developer.mozilla.org/en-US/docs/Web/API/Web_Locks_API)
- [Chrome: freezing on Energy Saver](https://developer.chrome.com/blog/freezing-on-energy-saver) and the [intent to ship](https://groups.google.com/a/chromium.org/g/blink-dev/c/OVoSqEhtpNI), which lists the exemptions
- [eventsource-parser](https://github.com/rexxars/eventsource-parser)
