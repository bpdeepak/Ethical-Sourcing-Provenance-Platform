# 0019. The SPA is served from the same origin as the API

Date: 2026-12-13
Status: accepted

## Context

The React app needs a home on Compose and on kind, and it calls the gateway. Separate origins mean CORS
preflights on every call and two hosts to explain in a demo. One image should also serve both environments,
whose Keycloak URLs differ.

## Decision

The browser sees one origin per environment. Static files come from an unprivileged nginx container, and
`/api` reaches the gateway.

- **Compose.** The frontend nginx serves the SPA (with the `index.html` fallback) and proxies `/api/` to the
  gateway. It listens on `127.0.0.1:${FRONTEND_HOST_PORT:-8090}`.
- **kind.** Envoy Gateway splits by `HTTPRoute` path prefix: `/api` and `/actuator/health` go to the gateway
  service, `/` goes to the frontend. `PathPrefix` matches pick the longest prefix, so `/api` wins over `/`.
- **Dev.** Vite on 5173 proxies `/api` to the Compose gateway.
- **Runtime config.** `config.js` (Keycloak authority, client id, API base) is rendered at container start from
  environment variables, so one image serves Compose and kind. The entrypoint writes it, and the nginx proxy
  snippet, into `/tmp` because the root filesystem is read-only.
- **Bundle under `/static/`.** Vite emits hashed files under `/static/`, not the default `/assets/`. The SPA
  has an `/assets/:id` route, and an nginx location for `/assets/` shadowed it so a reload on an asset page
  returned a 404. The Playwright run found this.
- **Tilt rebuilds the image.** The design doc said Tilt would live-update `dist/`. It does not: the container
  root filesystem is read-only, so files cannot be synced in. A frontend edit rebuilds and redeploys the image.
  This is a deliberate deviation from the design doc, and it makes the frontend loop slower than the Java
  services'. `make frontend-dev` (Vite) is the fast loop.

## Alternatives

- **Separate origins with CORS.** The gateway already answers CORS, so this works, but every API call pays a
  preflight and the demo has two hosts.
- **Serve the SPA from the gateway.** Couples a frontend release to the gateway and mixes a static server into
  a service that should only route and authorise.
- **Bake config into the build.** Needs one image per environment.

## Consequences

- Good: no CORS in the real paths, and one URL for the demo and a later tunnel.
- Good: one image, config from the environment, root filesystem stays read-only.
- Bad: nginx on Compose and Envoy on kind both carry routing rules, which can drift. A route change is made in
  two places.
- Bad: a path used by the SPA must never be an nginx or Envoy prefix, hence `/static/`.
- Known gap: on kind the frontend was checked by rendering the chart only. The kind smoke could not run in
  this phase because the host's inotify limit crashed kube-proxy, so the Envoy route split is unproven live.
