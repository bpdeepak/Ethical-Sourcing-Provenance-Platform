# 0011. Spring Data JDBC for persistence

Date: 2026-12-12
Status: accepted

## Context

The supplier service stores suppliers with their sites, and certificates, in PostgreSQL. It also needs
optimistic locking, domain events published on save, and later (phase 2b, provenance) recursive
lineage queries. The choice is between JPA/Hibernate, Spring Data JDBC and plain `JdbcClient`.

## Decision

Use **Spring Data JDBC**. There is no JPA or Hibernate on the classpath.

- Aggregates are the unit of persistence. `Supplier` owns its `Site` rows and is loaded and saved as one
  object. `Certificate` is its own aggregate and refers to a supplier by id, not by object reference.
- `@Version` on `Supplier` and `Certificate` gives optimistic locking. A stale save throws
  `OptimisticLockingFailureException`, which the API turns into 409 `concurrent-modification`.
- Aggregates collect domain events and expose them through `@DomainEvents` / `clearDomainEvents()`, so
  events are published when the repository saves.
- There is no lazy loading and no persistence context. What you load is what you get, so there are no
  surprise queries and no session to keep open.
- Flyway owns the schema (`V1` to `V4`); entities do not generate DDL.
- Where a derived query does not fit, the code uses hand-written SQL through `JdbcClient` (supplier search and
  its count, the supplier code sequence, and the trust history: the source-event dedupe check, insert and read).
- Recursive CTEs for provenance lineage arrive in phase 2b and will be plain SQL through `JdbcClient`.

## Alternatives

- **JPA/Hibernate:** the familiar default, but lazy loading, the persistence context and dirty checking add
  behaviour that is hard to see. Aggregate boundaries are only a convention there. Recursive queries end up as
  native SQL anyway.
- **Plain `JdbcClient` only:** fully explicit, but we would rewrite aggregate mapping, `@Version` handling and
  domain event publication for every aggregate.

## Consequences

- Good: small, predictable mapping; aggregate boundaries are enforced by the model; SQL stays visible.
- Good: optimistic locking and event publication come from the framework rather than our code.
- Bad: no derived joins across aggregates, so cross-aggregate reads need hand-written SQL.
- Bad: saving an aggregate with children rewrites the child collection (delete and insert), so large child
  collections would be costly. Sites are few per supplier, so this is accepted.
- Keep in mind: each new aggregate needs its own repository and an explicit decision about what it owns.
