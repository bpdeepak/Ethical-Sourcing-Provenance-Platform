# 0018. Service-to-service calls use OAuth2 client credentials

Date: 2026-12-13
Status: accepted

## Context

Provenance calls supplier's eligibility endpoint ([ADR 0017](0017-ethical-check-fails-closed.md)). Forwarding
the user's token would give the call the user's rights, and a supplier user cannot read another supplier's
eligibility. The call needs its own identity.

## Decision

Provenance authenticates to supplier as itself through [Keycloak](0003-keycloak-identity-provider.md) with the
client credentials grant.

- **Client.** `esp-provenance` is a confidential client with service accounts only (no browser flows, no
  password grant). Spring's OAuth2 client fetches and caches the token and refreshes it before expiry.
- **Least privilege.** Its service account has the realm role `service` and nothing else, and an audience
  mapper adds `esp-api`, so supplier's existing audience check accepts it. Supplier's eligibility check accepts
  `service` or `officer` (`user.requireAny`), and no other supplier operation grants `service` anything.
- **Issuer.** The token's `iss` is the public Keycloak URL (`ESP_SECURITY_ISSUER`) even when fetched from
  inside the network. Supplier checks `iss` equal to that value, unchanged.
- **Secret handling.** The realm file contains the placeholder `${PROVENANCE_CLIENT_SECRET}`, which Keycloak
  substitutes from its environment at import. No secret literal is committed. `.env.example` carries a dev
  value only, Compose requires the variable, and on kind `scripts/kind-secrets.sh` puts it in the `esp-secrets`
  Kubernetes Secret.
- **Fail closed.** A token fetch has the same 1 s / 2 s timeouts, and a failed fetch is treated as the supplier
  being unavailable, so a Keycloak outage becomes a 503, never an unauthenticated call.

## Alternatives

- **Forward the user's token:** wrong rights, and it fails for supplier users.
- **Shared static API key:** no expiry, no rotation story, no audit of who called.
- **Service mesh mTLS:** a good production answer, but needs a mesh and does not carry roles.
- **Own token-exchange (RFC 8693):** useful when the user identity must propagate, which it does not here.

## Consequences

- Good: provenance has a narrow, revocable identity, and Keycloak logs its token requests.
- Good: no secret in git.
- Bad: Keycloak is now on the write path for token refresh (cached, so a blip does not matter immediately).
- Bad: the realm is import-once. An existing Keycloak must be re-created (fresh volume or pod) to get the new
  client and demo users, and the `.env` needs `PROVENANCE_CLIENT_SECRET`.
- Rotating the secret means changing it in `.env` or the Kubernetes Secret and re-importing the realm.
