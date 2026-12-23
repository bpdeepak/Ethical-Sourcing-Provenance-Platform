# 0029. An append-only action log, written through the outbox

Date: 2026-12-23
Status: accepted

## Context

Every decision an officer, auditor or supplier takes must be traceable to a person. The decisions happen in the
supplier and compliance services, and the log must not say something happened that did not, or miss something
that did.

## Decision

`@Audited` in the platform starter marks a service method. When it succeeds, `actions.ActionRecorded` is
published through that service's outbox (ADR 0012) to `actions.events.v1` (3 partitions, kept forever, key =
subject id). `notification-service` stores it in `action_log`; officers read it at `GET /api/actions`.

- **Transaction order:** the transaction advisor runs last, so an aspect cannot reliably run inside it. The
  audit aspect opens the transaction itself and the method joins it. It runs after `@EthicalCheck`, so no
  connection is held during that HTTP call.
- **All or nothing:** any exception, checked too, rolls the action back and records nothing. If the entry
  cannot be written to the outbox, the action rolls back.
- **Append-only:** database triggers refuse update, delete and truncate on `action_log`. A redelivered event is
  dropped by its id.
- **Ids, not names:** an entry holds the actor's Keycloak id, roles and supplier id. The topic is kept forever,
  so personal data does not belong in it; a screen resolves names when it shows them.
- **Nobody signed in:** the actor is `system`, with no roles.

What is not logged:

- **Refused or failed actions:** this is a record of what changed, not a security log.
- **Self-calls:** the aspect is a proxy, so a method called from its own class is not recorded.
- **`REQUIRES_NEW` methods:** must not be used with `@Audited`. The method would commit on its own before the
  entry is written, so the two could diverge. Nothing enforces this; only the annotation's Javadoc says it.
- **Provenance writes:** the hash-chained ledger already records them (ADR 0015).
- **Automatic changes** such as a trust-score ban or a certificate expiring: nobody decided them, and they
  have their own events.

## Alternatives

- **An audit table in each service:** no new topic, but three places to query and each service to secure.
- **Database triggers on the domain tables:** catch every write, but know neither the user nor the intent.

## Consequences

- Good: one log across services, and a new audited method is one annotation.
- The log is eventually consistent, and starts when this version is deployed; earlier actions are not in it.
- Nothing forces a new decision method to carry the annotation.
