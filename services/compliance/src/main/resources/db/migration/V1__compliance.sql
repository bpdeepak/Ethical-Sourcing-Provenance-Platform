CREATE TABLE rule (
    id         uuid PRIMARY KEY,
    type       text        NOT NULL CHECK (type IN ('YIELD_EXCEEDED', 'TRUST_SCORE_BELOW', 'SUPPLIER_BANNED', 'CERTIFICATE_EXPIRING')),
    name       text        NOT NULL,
    severity   text        NOT NULL CHECK (severity IN ('LOW', 'MEDIUM', 'HIGH', 'CRITICAL')),
    params     jsonb       NOT NULL DEFAULT '{}',
    enabled    boolean     NOT NULL DEFAULT true,
    created_at timestamptz NOT NULL,
    updated_at timestamptz NOT NULL,
    version    bigint      NOT NULL DEFAULT 0
);

CREATE TABLE rule_violation (
    id              uuid PRIMARY KEY,
    rule_id         uuid        NOT NULL REFERENCES rule (id),
    rule_version    bigint      NOT NULL,
    params_snapshot jsonb       NOT NULL,
    supplier_id     text        NOT NULL,
    source_event_id uuid,
    dedupe_key      text        NOT NULL,
    evidence        jsonb       NOT NULL DEFAULT '{}',
    affects_trust   boolean     NOT NULL,
    occurred_at     timestamptz NOT NULL,
    -- the live alert this violation raised or joined; set right after insert, so no FK ordering issue
    alert_id        uuid
);
CREATE INDEX rule_violation_by_supplier ON rule_violation (supplier_id, occurred_at DESC);

CREATE TABLE alert (
    id           uuid PRIMARY KEY,
    rule_id      uuid        NOT NULL REFERENCES rule (id),
    violation_id uuid        NOT NULL REFERENCES rule_violation (id),
    supplier_id  text        NOT NULL,
    severity     text        NOT NULL CHECK (severity IN ('LOW', 'MEDIUM', 'HIGH', 'CRITICAL')),
    title        text        NOT NULL,
    dedupe_key   text        NOT NULL,
    status       text        NOT NULL CHECK (status IN ('OPEN', 'ACKNOWLEDGED', 'RESOLVED', 'DISMISSED')),
    note         text,
    raised_at    timestamptz NOT NULL,
    updated_at   timestamptz NOT NULL,
    updated_by   text,
    version      bigint      NOT NULL DEFAULT 0
);
-- At most one live alert per rule and subject, enforced by the database across replicas
CREATE UNIQUE INDEX alert_live_key ON alert (rule_id, dedupe_key) WHERE status IN ('OPEN', 'ACKNOWLEDGED');
ALTER TABLE rule_violation ADD CONSTRAINT rule_violation_alert_fk FOREIGN KEY (alert_id) REFERENCES alert (id);
CREATE INDEX rule_violation_by_alert ON rule_violation (alert_id);
CREATE INDEX alert_by_status ON alert (status, raised_at DESC);

CREATE TABLE audit (
    id          uuid PRIMARY KEY,
    supplier_id text        NOT NULL,
    site_id     text,
    standard    text        NOT NULL CHECK (standard ~ '^[A-Z][A-Z_]{1,31}$'),
    scope       text        NOT NULL,
    auditor_id  text        NOT NULL,
    due_date    date        NOT NULL,
    status      text        NOT NULL CHECK (status IN ('SCHEDULED', 'IN_PROGRESS', 'CLOSED', 'CANCELLED')),
    outcome     text        CHECK (outcome IN ('PASSED', 'FAILED')),
    summary     text,
    created_at  timestamptz NOT NULL,
    updated_at  timestamptz NOT NULL,
    version     bigint      NOT NULL DEFAULT 0
);
CREATE INDEX audit_by_supplier ON audit (supplier_id);
CREATE INDEX audit_by_auditor ON audit (auditor_id);

CREATE TABLE finding (
    id          uuid PRIMARY KEY,
    audit_id    uuid        NOT NULL REFERENCES audit (id) ON DELETE CASCADE,
    category    text        NOT NULL CHECK (category IN ('LABOUR', 'HEALTH_SAFETY', 'ENVIRONMENT', 'TRACEABILITY', 'OTHER')),
    severity    text        NOT NULL CHECK (severity IN ('MINOR', 'MAJOR', 'CRITICAL')),
    description text        NOT NULL,
    evidence    text,
    recorded_at timestamptz NOT NULL
);
CREATE INDEX finding_by_audit ON finding (audit_id);

-- Status and score carry their own event time so events of different kinds cannot block each other;
-- a row may exist before Registered arrives (name null, defaults until the first event of each kind)
CREATE TABLE supplier_view (
    supplier_id     text PRIMARY KEY,
    name            text,
    status          text        NOT NULL DEFAULT 'PENDING',
    trust_score     int         NOT NULL DEFAULT 70,
    status_event_at timestamptz NOT NULL DEFAULT 'epoch',
    score_event_at  timestamptz NOT NULL DEFAULT 'epoch'
);

CREATE TABLE certificate_view (
    certificate_id text PRIMARY KEY,
    supplier_id    text   NOT NULL,
    standard       text   NOT NULL,
    materials      text[] NOT NULL DEFAULT '{}',
    valid_to       date   NOT NULL,
    status         text   NOT NULL
);
CREATE INDEX certificate_view_by_expiry ON certificate_view (status, valid_to);

CREATE TABLE yield_reference (
    input_material  text NOT NULL,
    output_material text NOT NULL,
    input_unit      text NOT NULL,
    output_unit     text NOT NULL,
    min_yield       numeric NOT NULL,
    max_yield       numeric NOT NULL,
    PRIMARY KEY (input_material, output_material, input_unit, output_unit),
    -- min 0 allows same-material leftovers (X to X: 0 to 1.0)
    CHECK (0 <= min_yield AND 0 < max_yield AND min_yield <= max_yield)
);

CREATE TABLE processed_event (
    consumer     text        NOT NULL,
    event_id     uuid        NOT NULL,
    processed_at timestamptz NOT NULL,
    PRIMARY KEY (consumer, event_id)
);
