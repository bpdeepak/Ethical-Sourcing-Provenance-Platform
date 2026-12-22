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
- `TrustPolicy` maps a `TrustInput` (`CertificateExpiredInput`, `AuditClosedInput`, `RuleViolatedInput`) to a
  delta:

  | Input | Delta |
  | --- | --- |
  | Certificate expired | -10 |
  | Audit `PASSED` | +5 |
  | Audit `FAILED` | -20, -10 per critical finding, -5 per major, at most -50 in total |
  | Rule violated with `affectsTrust` | `LOW` -2, `MEDIUM` -5, `HIGH` -10, `CRITICAL` -20 |

  Audit and rule inputs arrive from `compliance.events.v1` (ADR 0024). A violation without `affectsTrust` is
  ignored and writes no history row. The delta applies whatever the supplier's status.
- A drop below 40 bans the supplier automatically, only if it is APPROVED (`SupplierBanned` with
  `automatic: true`). Manual ban and reinstate remain officer actions and do not touch the score.
- Approve and reinstate are deliberate officer decisions, so a supplier can be APPROVED with a score below 40:
  the score is an input to those decisions, not a gate. Auto-ban only fires when a score drop crosses the
  threshold.
- Every change is stored in `trust_score_change` with the cause and reason, and emitted as `TrustScoreChanged`.
  An input that the clamp turns into no change still writes a row with delta 0, so a replay is recognised.
- Idempotency: `source_event_id` is unique, and `apply` skips an id already recorded, so a redelivered event
  changes nothing.
- Concurrency: `Supplier` is optimistically locked. `apply` is `@Retryable` on
  `OptimisticLockingFailureException` (Framework 7 resilience: 5 attempts in total, short jittered backoff) and
  `@Transactional`. Retry wraps the transaction, so each attempt is a new transaction that reloads the supplier;
  `TrustScoreConcurrencyIT` proves this with distinct transaction ids.
- `TrustEventsListener` is `@Async @TransactionalEventListener` and has no transaction of its own, so an
  attempt holds one database connection, not two. The Modulith event registry still tracks and completes it.
- Recovery: a publication can stay incomplete if the pod dies after the expiry job commits or all five attempts
  fail, and the certificate is already EXPIRED so the job never re-emits. The staleness monitor
  (`spring.modulith.events.staleness.*`, 5 minutes) marks stuck in-flight publications FAILED, and
  `StaleTrustEventsResubmitter` resubmits incomplete publications older than `esp.trust.resubmit.min-age`
  every `esp.trust.resubmit.interval` (both default 5 minutes). Resubmission is safe because of the dedupe above.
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
- Bad: after all five attempts fail, the adjustment waits for the next resubmission run, up to about 10 minutes.
