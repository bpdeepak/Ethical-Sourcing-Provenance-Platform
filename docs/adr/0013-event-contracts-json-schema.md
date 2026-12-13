# 0013. Event contracts as versioned JSON Schema

Date: 2026-12-12
Status: accepted

## Context

Services will consume each other's events, so the shape of a message is an API. It needs one definition that
producers test against and consumers can rely on, with a rule for changing it.

## Decision

Events are JSON with a common envelope, described by JSON Schema in `libs/contracts`.

- Envelope fields: `eventId` (UUID), `type` (for example `supplier.SupplierApproved`), `version`,
  `occurredAt`, `traceparent` (nullable), `producer`, `subject` (the aggregate id, also the Kafka key) and
  `payload`. The payload never repeats `eventId` or `occurredAt`.
- One topic per aggregate stream: `supplier.events.v1`, 3 partitions, keyed by supplier id, replication factor
  from `ESP_KAFKA_REPLICATION_FACTOR`. Certificate events ride the same topic so one supplier's events keep
  their order. The `esp-event-type` header repeats the type for cheap filtering.
- Schemas are JSON Schema draft 2020-12, one `envelope.v1.json` plus one `<type>.v<n>.json` per payload, all
  with `additionalProperties: false`. `ContractSchemas` validates with networknt json-schema-validator 3.0.9
  (Jackson 3) and turns **format assertions on**, because 2020-12 treats `format` as an annotation by default.
- `EventContractTest` in the supplier service scans for classes annotated `@Externalized` and fails unless
  each has a sample and maps to a valid envelope, so a new event cannot ship without a schema.
- Versioning: an additive, optional change keeps the version. A breaking change (removed or retyped field, new
  required field) gets `.v2` schemas and a new `supplier.events.v2` topic, published alongside v1 until
  consumers move.

## Alternatives

- **Avro with a schema registry:** compact and has compatibility checks, but adds a registry to run on Compose
  and kind and a build-time codegen step, for a handful of events and consumers we control. Revisit if volume or
  the number of consumers grows.
- **Unversioned JSON from the domain classes:** no extra work, but any refactor silently changes the contract.

## Consequences

- Good: the contract is plain files, checked in the build, readable by non-Java consumers.
- Good: `additionalProperties: false` makes drift visible, since adding a field forces a schema edit.
- Bad: no registry enforces compatibility between versions; the versioning rule is by convention and review.
- Bad: `additionalProperties: false` means a consumer using these schemas rejects fields added by a newer
  producer, so consumers should validate leniently or upgrade first.
- Known gap: `traceparent` is always null for now (see ADR 0012).
