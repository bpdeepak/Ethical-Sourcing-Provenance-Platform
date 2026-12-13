# 0012. Transactional outbox with Spring Modulith and Namastack

Date: 2026-12-12
Status: accepted

## Context

When a supplier is approved, banned or a certificate expires, other services must hear about it, but a
database commit and a Kafka send cannot be one transaction. Writing the row and publishing separately risks
a change without an event, or an event for a change that rolled back. Events for one supplier must also
arrive in the order they happened.

## Decision

Write events to an outbox table in the same transaction as the change, and publish them to Kafka afterwards.
Use **Spring Modulith 2.2.0** event externalization with `spring.modulith.events.externalization.mode=outbox`,
which hands records to the **Namastack JDBC outbox**. The Modulith BOM resolved Namastack 1.10.1.

- Events are annotated `@Externalized("supplier.events.v1::#{supplierId()}")`: topic, then the Kafka key.
- Modulith's default module-listener externalization has no per-key ordering. In outbox mode the record key
  (the supplier id) becomes `outbox_record.record_key`, and Namastack holds later records for a key until
  earlier ones have completed. `SupplierEventsKafkaIT` checks that `record_key` is the supplier id and that
  Registered arrives before Approved; `OutboxResilienceIT` checks the order after an outage.
- Retry policy is set in `application.yml`: exponential backoff, 1 s initial delay, factor 2, capped at 60 s,
  `max-retries: 60`. That is roughly an hour of Kafka outage before a record is marked FAILED.
  `OutboxResilienceIT` pauses the Kafka container and shows a record failing more than 3 times (the library
  default limit) and still being delivered, in order, after Kafka returns. A Compose drill (stop Kafka, reject
  a supplier, start Kafka) had the event on the topic 13 s after Kafka restarted.
- Flyway owns the tables (`V2__event_outbox.sql`): `event_publication` from `spring-modulith-events-jdbc`
  2.2.0 and the `outbox_*` tables from `namastack-outbox-jdbc` 1.10.1, copied from the jars. Both libraries'
  schema initialisation is switched off, so a library upgrade needs the DDL re-diffed by hand.
- Delivery is at-least-once. The envelope's `eventId` is taken from the domain event, so a retry sends the
  same id. Consumers must dedupe by `eventId`; the first consumers arrive in phase 3.
- Producer settings are `acks=all` with idempotence enabled.

## Alternatives

- **Modulith module-listener externalization (default mode):** simpler, but no per-key ordering, as the
  reference documentation states. Order matters for a supplier's lifecycle.
- **Debezium change data capture:** strong ordering and no polling, but one more service to run on Compose
  and kind, with its own connector configuration.
- **Hand-rolled outbox:** fully ours, but we would rebuild partitioning, retry and ordering, which Namastack
  already provides.

## Consequences

- Good: no event without a committed change and none lost to a Kafka outage; order holds per supplier.
- Good: no extra infrastructure beyond Kafka and Postgres.
- Bad: completed rows are kept. Modulith's default completion mode is `update`, so `event_publication` rows get
  a completion date and stay, and Namastack keeps `COMPLETED` `outbox_record` rows unless
  `namastack.outbox.processing.delete-completed-records` is set. Neither is configured and there is no cleanup
  job yet, so both tables grow without bound.
- Bad: two outbox mechanisms, hence two sets of tables (`event_publication` registry and `outbox_*`).
- Bad: a record stuck for one supplier blocks later events for that supplier until it succeeds or hits FAILED.
- Bad: an outage longer than about an hour leaves FAILED records that need manual replay.
- Known gap: `traceparent` in the envelope is null. Namastack's `OutboxContextProvider` could carry it in
  `outbox_record.context`, but Modulith 2.2's Kafka handler drops the record metadata before mapping runs.
  Deferred to phase 7.
- Known gap: no consumer exists yet, so the dedupe-by-`eventId` rule is not exercised.
