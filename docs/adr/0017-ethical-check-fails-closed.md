# 0017. The ethical check is synchronous and fails closed

Date: 2026-12-13
Status: accepted

## Context

A ledger write is only valid if the supplier behind it is eligible: approved, not banned, holding a valid
certificate for the material, and (for site-bound writes) owning the site. Supplier owns that truth
(`GET /api/suppliers/{id}/eligibility?material=&site=`, see [ADR 0014](0014-trust-score-event-driven.md)).
Provenance must decide at write time, and a wrong "yes" is worse than a refused write.

## Decision

Provenance calls supplier synchronously before each write, through an `@EthicalCheck` aspect.

- **Aspect order.** The aspect runs at `HIGHEST_PRECEDENCE + 1` (Spring Security's
  `ExposeInvocationInterceptor` holds `HIGHEST_PRECEDENCE`), so it sits outside the transaction. No database
  connection is held during the remote call, and a test (`noConnectionHeldDuringCall`) proves it.
- **Fails closed.** `EthicalCheckAspect` throws `IllegalStateException` unless the
  method has exactly one `EthicalSubject` argument, and `EligibilityGate.require` throws it for a null actor, a
  null site or an empty materials list; a missing check is a 500, never a skipped one.
- **Per-material calls in parallel** on virtual threads, bounded in total by `esp.supplier.gate-timeout` (3 s).
  A TRANSFORM checks every input material and the output.
- **Timeouts and breaker, no retry.** The token client and the supplier client use 1 s connect and 2 s read
  timeouts. A Spring Cloud CircuitBreaker (Resilience4j) wraps the call: window 10, 50% failure rate,
  minimum 5 calls, 10 s open. An open breaker, a timeout or a connect failure returns 503 `supplier-unavailable`
  with `Retry-After: 5`. There is no retry: the caller owns the retry, and the write is idempotent by
  `requestId`.
- **Result mapping.** Not eligible: 422 with the reason codes. 404 from supplier: `UNKNOWN_SUPPLIER`
  (counts as a breaker success, the service answered). Any other 4xx: 503 plus an error log (it means
  provenance is misconfigured, for example a bad token) and ignored by the breaker. SHIP also checks that the
  recipient exists (`UNKNOWN_RECIPIENT`). Site ownership is checked by supplier through the `site` parameter.
- **Replays never call supplier.** A repeated `requestId` returns the stored result without the check.
- **The check-to-commit window.** The check happens before the transaction, so a supplier banned in between can
  still get one write through. The window is a few milliseconds plus the transaction. We accept it: the ledger
  is append-only and the ban is an event with a timestamp, so such a write can be found later.
- **Why Spring Cloud CircuitBreaker, not Spring Framework 7 resilience.** Framework 7 offers `@Retryable` and
  `@ConcurrencyLimit` ([ADR 0014](0014-trust-score-event-driven.md) uses `@Retryable`), but has no circuit
  breaker (see the Spring Framework reference page "Resilience", `core/resilience.html`). We want one, and the Spring Cloud abstraction keeps the Resilience4j choice behind an interface.

Drill on Compose: with supplier stopped, three creates each returned 503 in about 1.0 s; after it restarted the
same request returned 201. Details in the phase 2b PR.

## Alternatives

- **Local projection of eligibility** (consume supplier events, check locally): no runtime coupling and fast,
  but stale by the event lag, so a just-banned supplier could still write for seconds or longer, and it needs
  its own consumer and backfill. Revisit if supplier availability becomes a problem.
- **Fail open when supplier is down:** keeps writes flowing but defeats the point of the check.
- **Retry inside the call:** multiplies latency while the caller is waiting and hides outages.
- **Check inside the transaction:** shrinks the window but holds a connection across a network call.

## Consequences

- Good: a write that succeeded was eligible at the check, with no stale data.
- Good: supplier outages degrade to fast 503s, not hung requests or pool exhaustion.
- Bad: provenance writes depend on supplier being up. The breaker contains this, it does not remove it.
- Bad: one extra network hop per material per write.
