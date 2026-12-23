# 0024. Consuming events: retry topics, a dead-letter topic and idempotent handlers

Date: 2026-12-22
Status: accepted

## Context

Compliance and supplier are the first Kafka consumers. Delivery is at-least-once (ADR 0012), one bad message
must not stall a partition, and a redelivery must not raise a second alert or move a trust score twice.

## Decision

The platform starter holds the shared convention.

- **Parsing:** the value is validated against its JSON Schema (ADR 0013). Invalid JSON, a contract violation
  or an unknown type or version is a `PoisonEventException`.
- **Retries:** Spring Kafka non-blocking retries, 4 attempts in total with back-off 1 s, 4 s, 16 s, then the
  dead-letter topic. `PoisonEventException` and `NotFoundException` skip the retries. Settings:
  `ESP_EVENTS_ATTEMPTS`, `ESP_EVENTS_BACKOFF_INITIAL`, `ESP_EVENTS_BACKOFF_MULTIPLIER`.
- **Dead letters** are logged and counted in `esp.events.dead_lettered` (tags `topic`, `group`, `type`).
- **Topic names are per consumer group**, because with shared default names two groups on one topic would read
  each other's retries. The consuming application creates them (3 partitions).

| Source topic | Group | Retry topics | Dead-letter topic |
| --- | --- | --- | --- |
| `supplier.events.v1` | `compliance-service` | `supplier.events.v1.compliance-service-retry-0` to `-2` | `supplier.events.v1.compliance-service-dlt` |
| `provenance.events.v1` | `compliance-service` | `provenance.events.v1.compliance-service-retry-0` to `-2` | `provenance.events.v1.compliance-service-dlt` |
| `compliance.events.v1` | `supplier-service` | `compliance.events.v1.supplier-service-retry-0` to `-2` | `compliance.events.v1.supplier-service-dlt` |
| `compliance.events.v1` | `notification-service` | `compliance.events.v1.notification-service-retry-0` to `-2` | `compliance.events.v1.notification-service-dlt` |
| `supplier.events.v1` | `notification-service` | `supplier.events.v1.notification-service-retry-0` to `-2` | `supplier.events.v1.notification-service-dlt` |
| `actions.events.v1` | `notification-service` | `actions.events.v1.notification-service-retry-0` to `-2` | `actions.events.v1.notification-service-dlt` |

- **Idempotency in compliance:** `processed_event(consumer, event_id)` is inserted in the same transaction as
  the handler's effects; a conflict means the event is skipped.
- **Idempotency in supplier:** the unique `trust_score_change.source_event_id` (ADR 0014).
- **Ordering:** the key is the supplier id, so a supplier's events normally arrive in order, but a retried
  message can be overtaken. `supplier_view` keeps a separate timestamp for status and for score
  (`status_event_at`, `score_event_at`): an older event does not overwrite a newer value, and a ban and a
  score change from the same instant both apply. An expired certificate stays expired. Rules read the
  previous and new score from the event, not from the view. Trust deltas are additive, but clamping to 0..100
  means order can change the result slightly near the limits. We accept that bounded error.
- **Retention:** `supplier.events.v1`, `provenance.events.v1` and `compliance.events.v1` have
  `retention.ms=-1`, and consumer groups start at `earliest`, so a new consumer can rebuild its read models.

## Alternatives

- **Blocking retries in place, then a dead-letter topic:** keeps order, but one slow failure stalls every
  key on the partition.
- **Transactional inbox** (store every message, process from the database): strongest guarantees, but a
  second outbox-sized subsystem for little gain at this scale.

## Consequences

- Good: a failing message never blocks its partition, and every dropped one is visible.
- Bad: per-key ordering is lost for retried messages, so each new handler must tolerate that.
- Bad: nothing replays a dead-letter topic; that is manual.
- A consumer that starts first creates the source topic without its owner's retention setting, so the producing
  services set `spring.kafka.admin.modify-topic-configs: true`: the owner applies `retention.ms=-1` at every
  start, also to a topic that already exists. Consumer-side topic definitions carry no settings, so they never
  undo it. If both create the topic at the same instant, the owner's next start repairs it.
- Kafka in Compose has no volume, so recreating the Kafka container without resetting the databases leaves the read models
  stale. `make down` resets both.
