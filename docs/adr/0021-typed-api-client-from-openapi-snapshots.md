# 0021. The API client is typed from committed OpenAPI snapshots

Date: 2026-12-13
Status: accepted

## Context

The frontend must match the backend's types. Fetching `/v3/api-docs` needs a token at the gateway (the 2a gap)
and a running stack, which a frontend build should not need.

## Decision

Each service writes its OpenAPI document to `frontend/openapi/<service>.json`, and the frontend generates
types from those files.

- **Snapshot test.** A test in each service renders the document and compares it to the committed file. A
  difference fails the test. Running it with `-Desp.openapi.update=true` rewrites the file. The shared helper
  lives in the platform test code, so both services use the same logic.
- **Required and nullable.** A shared `RecordNullability` customizer marks every record component without
  `@Nullable` as required and every `@Nullable` one as nullable. Without it springdoc marks nothing required,
  and every generated field would be optional.
- **`CurrentUser` is hidden** from the documents. It is the resolved principal argument, not a request
  parameter.
- **Generation.** `npm run gen:api` runs `openapi-typescript` into `src/api/*.d.ts`, committed. Calls go
  through `openapi-fetch`. TanStack Query hooks are written by hand per screen.
- **CI.** The frontend job runs `gen:api` and fails on `git diff --exit-code src/api`, so a snapshot change
  without regenerated types cannot merge.

## Alternatives

- **`orval` generating Query hooks.** Less code, but the generated hooks hide the cache keys that must be
  reasoned about after writes.
- **Fetch the docs through the gateway at build time.** Needs a running stack and a token to build.
- **Make `api-docs` public.** Exposes the API surface to close a tooling gap.

## Consequences

- Good: a backend change that alters the contract fails a test, then fails the frontend build until types are
  regenerated.
- Good: the frontend builds from the repo alone.
- Bad: an intended API change touches three places: code, snapshot, generated types.
- Bad: types are only as honest as the annotations: a missing `@Nullable` makes the client believe a field is
  always present.
