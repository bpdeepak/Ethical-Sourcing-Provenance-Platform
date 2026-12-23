# 0025. The audit-failure flow is choreography, with a feedback-loop guard

Date: 2026-12-22
Status: accepted

## Context

A failed audit should lower the supplier's trust score, ban the supplier below the threshold and raise alerts.
This spans two services, and rules react to trust changes while rule violations can change trust.

## Decision

Each service reacts to events; there is no orchestrator.

```
auditor closes audit FAILED --AuditClosed--> supplier: trust drops; below 40 an APPROVED supplier is banned
supplier --TrustScoreChanged, SupplierBanned--> compliance: TRUST_SCORE_BELOW, SUPPLIER_BANNED
compliance --RuleViolated (affectsTrust=false), AlertRaised-->  (notification service, ADR 0027)
```

- **No compensation:** every step is a fact, not a reservation. A closed audit stays closed even if a later
  step is slow or fails; that step is retried or dead-lettered (ADR 0024).
- **Loop guard:** only a rule that judges the supplier's own behaviour (`YIELD_EXCEEDED`) sets
  `affectsTrust`. Rules that react to trust or ban state never do, so a trust drop cannot cause another one.
  `TRUST_SCORE_BELOW` also fires only when the score crosses the threshold downwards.
- **One trust hit per event:** all rules for one source event run in one transaction, and only the most
  severe violation keeps `affectsTrust`. Several instances of a rule type cost trust once.
- The phase 5 risk model slots in after `TrustScoreChanged`, without changing these steps.

## Alternatives

- **Orchestrator (saga):** the flow is visible in one place, but it is a coordinator to build and keep in
  sync, and there is nothing to roll back.

## Consequences

- Good: each service owns its reaction, and compliance only reports facts.
- Bad: the flow is visible only in traces and the smoke test, so `scripts/smoke.sh` waits for each hop with a
  timeout.
- Bad: the result is eventually consistent; an officer sees the ban and the alerts a moment after closing.
- Any new rule that reacts to trust or ban state must leave `affectsTrust` false.
