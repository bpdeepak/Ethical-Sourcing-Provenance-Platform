# 0015. Provenance ledger: append-only events with a per-asset hash chain

Date: 2026-12-13
Status: accepted

## Context

Provenance must show where a product came from and make after-the-fact edits detectable. The database is
ours, so we cannot claim immutability, only tamper evidence. Assets also merge (yarn from several cotton lots)
and split, so history is a graph, not a line.

## Decision

Current state lives in `asset` (Spring Data JDBC, optimistic lock). Every change also appends a row to
`ledger_event`, in the same transaction as the state change. The ledger is the audit trail, not the source of
state.

- **Hash chain per asset DAG.** Each event stores `prev_hashes` (the head hashes of the assets it touches, or of
  its inputs for a TRANSFORM) and its own `hash`. Each asset keeps `head_hash`. A garment's chain therefore
  reaches back through every input it was made from.
- **Hash input.** SHA-256 over RFC 8785 (JCS) canonical JSON of the event: type, actor, site, `occurredAt`
  truncated to microseconds (what Postgres stores), `prev_hashes` sorted, the asset list sorted by id, and the
  payload. Quantities are strings (`"12.500"`), never JSON numbers, so no float drift. A stored payload that
  contains a number is rejected by `CanonicalJson` and reported as a hash mismatch.
- **The hash depends on enum constant names.** `LedgerType` and `AssetRole` names are hashed as written.
  Renaming a constant breaks every old hash; add new constants, never rename.
- **Append-only in the database.** `BEFORE UPDATE OR DELETE` triggers on `ledger_event`, `ledger_event_asset`
  and `lineage_edge` raise an exception, and a statement-level trigger blocks `TRUNCATE`. The app role owns
  its tables, so `REVOKE TRUNCATE` would not bind it; a trigger does. This stops application bugs and a
  compromised app, not a superuser, who can disable triggers or rewrite rows.
- **Verify detects what the triggers cannot.** `GET /api/provenance/assets/{id}/verify` re-hashes the root's
  back graph and returns reasons `HASH_MISMATCH`, `PREV_HASH_MISMATCH` (checked first within an event, since
  `prev_hashes` is inside the hash and a forged link would otherwise always look like a hash mismatch) and
  `HEAD_MISMATCH`. It runs in one REPEATABLE READ read-only transaction so concurrent writes cannot produce a
  false alarm, and it is bounded by the lineage node cap ([ADR 0016](0016-lineage-recursive-ctes.md)).
- **Idempotency key in the body.** Every write carries a client `requestId` (UUID) that is unique per acting
  supplier in `ledger_event` (`UNIQUE (actor_supplier_id, request_id)`). A replay returns the asset's current state, not its state at that event, so a retry after a
  later write shows the newer state; holder and consignee are null when the caller no longer has custody, as in
  `GET /assets/{id}`. A reused `requestId` with a different body is a 409.
- **Events leave through the outbox.** `LedgerEventRecorded` is published in the same transaction
  ([ADR 0012](0012-transactional-outbox-modulith-namastack.md), contract in
  [ADR 0013](0013-event-contracts-json-schema.md)). The Kafka key is the acting supplier id. SHIP and RECEIVE
  have different actors and can arrive out of order, so consumers order by asset state, not by arrival.

## Alternatives

- **Event sourcing** (state rebuilt from events): the strongest audit story, but every read needs projections,
  and nothing in phase 2 needs replay. A derived ledger beside plain state is far simpler to query.
- **Ledger only, no hashes:** append-only triggers alone give no way to notice a superuser edit.
- **One global hash chain:** serialises every write behind one head and bottlenecks. Per-asset chains lock only
  the assets touched.
- **Blockchain or external notary:** disproportionate here, and it adds an operational dependency. A periodic
  anchor of heads could be added later.

## Consequences

- Good: tampering with any stored event, link or head shows up in verify with a reason.
- Good: unrelated assets never contend on a head.
- Bad: the hash format is frozen. Changing field order, encodings or enum names needs a versioned hash.
- Bad: verify cost grows with the lineage, hence the node cap and 5 s statement timeout.
- Known limit: a superuser who rewrites an event and recomputes every later hash up to the head, and the head
  too, is not detected. Only an external anchor of head hashes would close that.
- Closed in 2c: a write on an asset the caller cannot see now answers 404 `not-found`, like a read, so the
  conflict codes no longer reveal that an unseen asset exists. `not-holder` and `not-consignee` (409) are
  only returned to callers who can see the asset.
- Closed in 2c: verify no longer shows a former holder the chain's event count (`eventsChecked` is null for
  callers without custody).
- Closed in 2c: for a former holder, verify checks only events up to its own last event on the asset (the
  same cutoff as the asset detail) and skips the head comparison, so `valid` and `firstBroken` say nothing
  about history after it let go. A break inside its own history is still reported.
