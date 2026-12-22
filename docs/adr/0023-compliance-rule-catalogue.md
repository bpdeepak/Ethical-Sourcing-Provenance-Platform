# 0023. A typed rule catalogue instead of an expression language

Date: 2026-12-22
Status: accepted

## Context

Compliance officers need to author rules (yield limits, trust thresholds, certificate expiry) that are
evaluated against events. The rules must be safe to run and each violation must be explainable later.

## Decision

The rule **types** are code; officers create **instances** of a type with typed parameters, a severity and an
enabled flag.

- Types: `YIELD_EXCEEDED` (ledger `TRANSFORM`), `TRUST_SCORE_BELOW` (downward crossing only),
  `SUPPLIER_BANNED`, `CERTIFICATE_EXPIRING` (daily scan). `GET /rule-types` returns a JSON Schema of each
  type's parameters. Flyway seeds one instance of each.
- A violation stores the rule version and a snapshot of its parameters, so history still makes sense after a
  rule changes. Rules are disabled, never deleted, and are not applied to past events.
- At most one live alert exists per `(rule, dedupe key)`, enforced by a partial unique index. Later
  violations link to it.
- **Yield check:** quantities are normalised within one unit dimension. The total output is compared with
  total input times the largest reference yield among the material pairs present, plus the tolerance. Yield is
  also checked **per output material**: each output may not exceed total input times the largest yield into
  that material. Without this, a same-material leftover row (limit 1.0) would raise the limit of the real
  product.
- **A transform with no matching reference row is not checked.** If any input/output material pair present has
  no row in `yield_reference`, or units are unknown or mixed, the rule does not apply to the whole event.
  Why: a missing row means nobody has described that pair, and failing closed would alert on every uncovered
  transform. The skip is counted in `esp.rules.not_applicable` (tag `rule_type`).

## Alternatives

- **A small expression language:** most flexible, but costs a parser, sandboxing, error messages and an
  editor, and is easy to get wrong in ways that matter (injection, performance).
- **Hard-coded rules with an on/off switch and a threshold:** almost no authoring.

## Consequences

- Good: each type is a small unit-tested class, no user code runs, and violations explain themselves.
- Bad: a new type needs a deploy.
- Bad: adding one material without a reference row to a transform turns the yield check off for that
  transform. Watch the metric and keep the reference table complete. The table is read-only in the API and
  changes through a migration.
- The daily scan records each certificate once per rule: later runs add no violation, event or alert, even
  after an officer resolves or dismisses the alert. A renewed certificate has a new id and is recorded again.
- Bad: an officer who dismisses an expiry alert by mistake gets no second reminder.
