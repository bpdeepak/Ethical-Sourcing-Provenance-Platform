# 0003. Keycloak as identity provider

Date: 2026-12-12
Status: accepted

## Context

Services are stateless OAuth2 resource servers: they validate bearer JWTs and map roles
(`officer`, `supplier`, `auditor`) and a `supplier_id` claim to a `CurrentUser`.
We need an issuer with users, roles and tokens that behaves like a production IdP.

## Decision

Use Keycloak 26.8 with a committed realm export for repeatable local and kind setups.

- Issuer and key locations are configured separately. The `iss` claim carries the public URL
  (`http://localhost:8180/realms/esp`), while keys are fetched from an internal address
  (`esp.security.jwk-set-uri`). OIDC discovery would hand back one URL for both, which fails
  inside containers where the public host is not reachable, so the decoder validates the issuer
  explicitly instead of discovering it.
- Tokens must contain the audience `esp-api`. Signature and issuer alone prove the token came
  from our realm, not that it was meant for this API; any other client in the realm could
  otherwise replay its tokens here.

## Alternatives

- Spring Authorization Server: fewer moving parts, but it is a library to build and operate,
  with no admin UI or realm export, and it teaches less about a real-world IdP.

## Consequences

- One more heavy container (Keycloak plus its database) in Compose and kind.
- Demo realm users carry intentional demo passwords.
