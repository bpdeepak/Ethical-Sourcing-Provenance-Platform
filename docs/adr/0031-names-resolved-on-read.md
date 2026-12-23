# 0031. Names in the action log are resolved when it is read

Date: 2026-12-23
Status: accepted

## Context

The action log holds Keycloak ids, not names ([ADR 0029](0029-audited-action-log.md)): its topic is kept forever.
An officer reading it needs to see who acted.

## Decision

`GET /api/actions` adds `actorName` to each entry. `notification-service` asks the Keycloak Admin API, with the
service account it already uses for recipients, and stores nothing.

- **Name:** first and last name, or the username if both are empty. `system` is never looked up.
- **Cache:** 10 minutes, in memory, per replica. A deleted user is cached as having no name. The cache is never
  evicted: one entry per person seen is small until there are many thousands.
- **Outage:** the log still loads. After the first failed lookup the rest of the page is not looked up, so the
  request waits for one timeout, not one per person (1 s to connect, 2 s to read). Names still in the cache are
  shown; the others, expired ones too, are left out and the screen shows a short id. Failures are not cached, so
  the next request tries again.

## Alternatives

- **Store names with the entry:** no lookup, but personal data in a permanent topic and an append-only table, and a
  rename would never show.
- **Resolve in the browser:** the app would need the right to read users from Keycloak, or a new endpoint that does
  the same lookup.

## Consequences

- Good: names are current, and no personal data is stored.
- A rename or deletion shows up to 10 minutes late. A deleted user's entries show the id only.
- A page with many uncached people makes one Keycloak call for each, one after another.
