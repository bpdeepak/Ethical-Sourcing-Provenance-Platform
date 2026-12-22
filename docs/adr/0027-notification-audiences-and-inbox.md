# 0027. Notifications go to audiences, and email is a queue in Postgres

Date: 2026-12-23
Status: accepted

## Context

Officers, auditors and suppliers must hear about events that concern them, in an inbox and by email. The
events already exist on Kafka. Delivery is at-least-once, the topics keep their whole history, and the mail
server or Keycloak can be down.

## Decision

A new `notification-service` consumes `compliance.events.v1` and `supplier.events.v1` with the retry and
dead-letter convention of ADR 0024, and stores one row per event and audience.

| Event | Audience | Kind |
| --- | --- | --- |
| `compliance.AlertRaised` | all officers | `ALERT_RAISED`, with the alert's severity |
| `compliance.AuditScheduled` | the assigned auditor | `AUDIT_ASSIGNED` |
| `compliance.AuditScheduled` | the supplier | `AUDIT_SCHEDULED` |
| `compliance.AuditClosed` | the supplier | `AUDIT_CLOSED` |
| `supplier.SupplierBanned` | the supplier | `SUPPLIER_BANNED` |
| `compliance.RuleViolated`, rule `CERTIFICATE_EXPIRING` | the supplier | `CERTIFICATE_EXPIRING` |

Other known events are ignored. Suppliers never see alerts.

- **Audiences, not user lists.** A row is addressed to `OFFICER`, `SUPPLIER` plus supplier id, or `USER` plus
  Keycloak id. The reader's token decides what they see, so the inbox needs no user lookup. Read state is per
  user. The unique key (source event, audience) makes redelivery harmless.
- **Read all** takes a time, and marks everything visible that was stored up to it.
- **Email is a queue.** The job is inserted in the same transaction as the notification, and a scheduled worker
  sends it, so a mail or Keycloak outage never blocks Kafka. A failed job is tried 8 times, with a delay from
  30 s doubling to at most 30 min, then marked `FAILED` and counted in `esp.notifications.email_failed`.
  That counter is only exported over OTLP, when `ESP_OTEL_ENABLED` is true (off in plain `make up`); the
  actuator exposes just health and info.
- **Recipients are looked up in Keycloak at send time**, and only enabled users with a verified address get
  mail. A supplier user needs the `supplier` role as well as the matching `supplier_id`, as for the inbox.
- **No email for old events.** An event older than 1 hour (`ESP_EMAIL_MAX_AGE`) goes to the inbox only. A new
  consumer reads the topics from the start, and would otherwise mail the whole history.
- **Preferences:** email is on by default. Officers also set a minimum severity (default `HIGH`), which applies
  only to `ALERT_RAISED`. Preferences never hide anything from the inbox.

## Alternatives

- **One row per user:** read state and history per person are simpler, but storing an event needs the user list,
  so Keycloak would be in the consume path.
- **Send from the Kafka listener:** no queue table, but a slow or missing mail server stalls the partition.

## Consequences

- An officer who joins later sees older notifications as unread.
- Read all can mark a notification read unseen, if it was stamped before the given time but committed after
  the client listed the inbox. It stays in the inbox.
- Email can arrive twice: after a crash between sending and recording, or when one send takes longer than the
  2 minute lease and a second worker takes the job.
- Officers are found by direct role assignment only; a role granted through a group or a composite role would
  be missed. The realm has neither.
- Cancelling an audit notifies nobody, because compliance publishes no event for it.
