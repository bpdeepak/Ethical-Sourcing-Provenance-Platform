# 0010. Operators for Kafka and Postgres on Kubernetes

Date: 2026-12-12
Status: accepted

## Context

The kind deployment needs Kafka and Postgres. Hand-written StatefulSets would have to cover bootstrap,
KRaft formatting, listeners, role and database provisioning, upgrades and backups ourselves, and this
repository also serves as a learning platform for how these are run in practice.

## Decision

- **Strimzi** (chart `1.3.1`): a `Kafka` plus one `KafkaNodePool` (KRaft, a combined controller and
  broker node) in namespace `esp`. The operator watches all namespaces. The Service `kafka` is an
  `ExternalName` alias of `kafka-kafka-bootstrap`, so `kafka:9092` from `deploy/config/common.env` works
  unchanged.
- **CloudNativePG** (chart `0.30.0`, operator 1.31.0): a `Cluster` `postgres` with one instance, managed
  roles and one `Database` per service database. Role passwords come from `kubernetes.io/basic-auth`
  secrets created by `scripts/kind-deploy.sh` from the same env file Compose uses. A Service `postgres`
  selects the primary (`cnpg.io/instanceRole: primary`); CNPG's own `postgres-rw` stays available.
- Version differences from Compose, because the operators lag upstream:
  - Strimzi 1.3.1 supports Kafka up to 4.3.2; Compose runs 4.4.0. kind uses 4.3.2 (previous minor, as
    the version policy allows). Clients are unaffected at this stage.
  - CNPG standard images (`ghcr.io/cloudnative-pg/postgresql:18`) do not bundle pgvector. Nothing needs it
    until phase 6, which will add it as a CNPG extension image.
- Operators are installed once by `scripts/kind-up.sh` with pinned chart versions in
  `scripts/tools.versions`; the application chart only holds custom resources.

## Alternatives

- Hand-written StatefulSets: fewer moving parts for one node, but we would rebuild what the operators
  provide and learn less about production practice.
- Bitnami charts: no longer a free, maintained source of pinned images.

## Consequences

- Two operators (about 0.6 GB of memory) run for one broker and one database; acceptable for a
  learning and development cluster.
- The esp chart cannot install before the operator CRDs exist, and its readiness is checked with
  `kubectl wait` because Helm does not track custom resources.
- Storage is the kind default (local-path); `make kind-down` deletes it all.
