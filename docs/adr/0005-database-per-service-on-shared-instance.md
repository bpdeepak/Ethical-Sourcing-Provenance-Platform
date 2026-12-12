# 0005. Database per service on one shared Postgres instance

Date: 2026-12-12
Status: accepted

## Context

Each service owns its data and schema (Flyway). Running six Postgres containers locally
costs memory and start time on a developer machine.

## Decision

Run one Postgres instance (`pgvector/pgvector:pg18`) in development with a separate database
per service (`supplier`, `provenance`, `compliance`, `document_ai`, `notification`, `risk_ml`),
each owned by a same-named role with its own password (`<NAME>_DB_PASSWORD` in `.env`).
An init script creates them on first start and is safe to re-run.

A service can only connect to its own database: roles are not superusers and databases are
owned individually, so cross-service reads fail at the database, not just by convention.
Services never share tables; they integrate through APIs and Kafka events.

## Alternatives

- One instance per service: closest to production isolation, but heavy for a laptop.
- One database with a schema per service: weaker isolation, since the default `public`
  grants and shared roles make accidental coupling easy.

## Consequences

- Dev shares one instance, so a noisy service can affect others; production should split instances.
- The init script only runs on an empty data volume; `docker compose down -v` re-creates everything.
- pgvector is available for the services that need embeddings.
