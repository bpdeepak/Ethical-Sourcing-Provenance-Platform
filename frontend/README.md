# Frontend

React 19 + TypeScript on Vite. TanStack Router (file-based routes) and Query, Tailwind v4 with shadcn/ui
components, `oidc-client-ts` for sign-in. npm only.

## Scripts

| Script              | What it does                                                                                                                                                |
| ------------------- | ----------------------------------------------------------------------------------------------------------------------------------------------------------- |
| `npm run dev`       | Vite on http://localhost:5173. `/api` proxies to `localhost:18080` (the Compose gateway with `GATEWAY_HOST_PORT=18080`). `make frontend-dev` runs the same. |
| `npm run build`     | Type-check, then build to `dist/` (assets under `/static/`, see [ADR 0019](../docs/adr/0019-spa-same-origin-serving.md)).                                   |
| `npm run lint`      | ESLint and `prettier --check`.                                                                                                                              |
| `npm run typecheck` | `tsc -b`.                                                                                                                                                   |
| `npm test`          | Vitest unit and component tests (Testing Library, MSW).                                                                                                     |
| `npm run gen:api`   | Regenerate `src/api/*.d.ts` from `openapi/*.json`.                                                                                                          |
| `npm run e2e`       | Playwright (needs the Compose stack and seed data).                                                                                                         |

## Structure

- `src/routes/`: file-based routes; `routeTree.gen.ts` is generated.
- `src/features/`: screens by area (actions, alerts, assets, audits, directory, ledger, me, notifications, record,
  rules, suppliers, trace). `live/` holds the stream that tabs share
  ([ADR 0030](../docs/adr/0030-one-live-stream-per-browser.md)).
- `src/auth/`: OIDC settings, provider, role guards. Tokens stay in memory ([ADR 0020](../docs/adr/0020-browser-auth-pkce-in-memory.md)).
- `src/api/`: typed client, problem-detail parsing, generated types.
- `src/ui/`, `src/components/ui/`: shared display parts and shadcn components.
- `src/styles/`: `tokens.css` and `app.css`. `src/theme/`: theme provider and toggle.
- `openapi/`: committed API snapshots written by the backend tests.
- `e2e/`: Playwright specs.

## Runtime config

The app reads `window.__ESP_CONFIG__` (`authority`, `clientId`, `apiBase`) from `/config.js`, loaded before the
bundle. `public/config.js` holds the dev defaults. In the container, `deploy/docker/frontend-entrypoint.sh`
renders it at start from `ESP_AUTHORITY` and `ESP_CLIENT_ID`, so one image serves Compose and kind. A missing
key is a startup error, not a silent default.

## API types

`openapi/*.json` (supplier, provenance, compliance, notification) are written by backend tests; do not edit them by
hand.
After a backend API change:

```bash
./gradlew :services:supplier:test --tests '*SupplierApiIT' :services:provenance:test --tests '*OpenApiSnapshotIT' \
  :services:compliance:test --tests '*OpenApiSnapshotIT' :services:notification:test --tests '*OpenApiSnapshotIT' \
  -Desp.openapi.update=true
cd frontend && npm run gen:api
```

Commit both. CI runs `gen:api` and fails if `src/api` differs from what is committed
([ADR 0021](../docs/adr/0021-typed-api-client-from-openapi-snapshots.md)).

## Tests

- **Unit and component:** `npm test`. API calls are mocked with MSW; auth is faked in `src/test/`.
- **End to end:** `BASE_URL=http://localhost:8090 npm run e2e` against Compose after `make up` and `make seed`
  (`BASE_URL` defaults to that). The demo slice runs once, the accessibility pass (axe) runs in the light and dark
  projects, one worker at a time because they share a ledger.
- **README screenshots:** `SAVE_SCREENSHOTS=1 npm run e2e` rewrites the light and dark
  `docs/assets/2c-asset-*.png` and `3c-alert-*.png`.

## Theming

- `src/styles/tokens.css` is a verbatim copy of `docs/design/tokens.css`, which the approved mockups also use.
  Change tokens in the design file and copy it over; do not edit the copy.
- Components use the token variables through Tailwind's `@theme` in `app.css`, never raw colours. The theme
  follows the OS and the toggle stores only the theme name in `localStorage`.
- shadcn's `accent` means a hover surface, but here `accent` is the moss fill. In components use `bg-muted`
  for hover and selected rows, not `bg-accent`.
