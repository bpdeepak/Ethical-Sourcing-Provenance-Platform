# 0014. Trust score moves only through domain events

Date: 2026-12-12
Status: accepted

## Context

A supplier's trust score (0 to 100) decides eligibility and, below a threshold, bans the supplier. Several
things will move it: certificate expiry now, audit results and rule violations from phase 3. If any caller can
set it, it cannot be audited or explained, and concurrent changes lose updates.

## Decision

The score changes only as the result of a domain event, through `TrustScoreService.apply`.

- New suppliers start at 70. The score is clamped to 0..100. Clients can never set it.
- `TrustPolicy` maps a cause to a delta. Certificate expiry is -10 today. `AUDIT_CLOSED` and `RULE_VIOLATED`
  exist as causes and throw until phase 3 defines their deltas.
- A drop below 40 bans the supplier automatically, only if it is APPROVED (`SupplierBanned` with
  `automatic: true`). Manual ban and reinstate remain officer actions and do not touch the score.
- Every change is stored in `trust_score_change` with the cause and reason, and emitted as `TrustScoreChanged`.
- Idempotency: `source_event_id` is unique, and `apply` skips an id already recorded, so a redelivered event
  changes nothing.
- Concurrency: `Supplier` is optimistically locked. `apply` is `@Retryable` on
  `OptimisticLockingFailureException` (Framework 7 resilience: 5 attempts in total, short jittered backoff) and
  `@Transactional`. Retry wraps the transaction, so each attempt is a new transaction that reloads the supplier;
  `TrustScoreConcurrencyIT` proves this with distinct transaction ids.
- `TrustEventsListener` is `@Async @TransactionalEventListener` and has no transaction of its own, so an
  attempt holds one database connection, not two. The Modulith event registry still tracks and completes it.
- `TrustCause` lives in the supplier module, not the trust module, so the dependency stays one way
  (trust to supplier), which `ModularityTest` verifies.

## Alternatives

- **Direct setter or REST endpoint:** simple, but unauditable and open to misuse.
- **Pessimistic locking:** avoids retries, but holds row locks across the event listener and scales worse than
  retrying the rare conflict.
- **Recompute the score from history on read:** always consistent, but the ban decision and eligibility check
  need the current value cheaply.

## Consequences

- Good: every score change has a cause, a reason and a source event, and replays are harmless.
- Good: concurrent expiries each cost exactly 10 points; one of them retries.
- Bad: the score is eventually consistent with the triggering event, as the listener runs asynchronously.
- Bad: if all five attempts fail, the adjustment is not applied until the event is resubmitted from the
  Modulith event registry.
- Known gap: only certificate expiry is wired. Audit and rule causes arrive in phase 3.
