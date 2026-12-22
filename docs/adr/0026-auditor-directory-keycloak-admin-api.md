# 0026. The auditor directory comes from the Keycloak Admin API

Date: 2026-12-22
Status: accepted

## Context

An officer assigns each audit to an auditor, so compliance must list the users who hold the realm role
`auditor` and reject any other id. Keycloak owns users (ADR 0003).

## Decision

Compliance calls `GET /admin/realms/esp/roles/auditor/users` with its own confidential client
`esp-compliance` (client credentials, ADR 0018).

- The client's service account has the realm role `service` and three `realm-management` client roles:
  `view-users`, `query-users` and `view-realm`. `view-realm` is needed because the endpoint looks the role up
  first: with only `view-users` and `query-users` it answers 403.
- The list is cached for five minutes. An id that is not in it triggers one refresh, so a new auditor can be
  assigned at once.
- If the lookup fails, the request gets 503 and the cause is logged. A stale list is not served.

## Alternatives

- **A local auditor table filled at first sign-in:** no call to Keycloak, but a new auditor cannot be
  assigned until they have signed in once.

## Consequences

- Good: one source of truth for users and roles.
- Bad: scheduling an audit depends on Keycloak once the cache has expired.
- Bad: `view-realm` also lets the service read the realm's configuration. It grants no writes, but the client
  secret is worth protecting.
- A removed auditor can still be assigned for up to five minutes.
