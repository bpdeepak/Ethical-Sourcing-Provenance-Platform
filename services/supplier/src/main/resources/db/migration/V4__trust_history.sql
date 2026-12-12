CREATE TABLE trust_score_change (
    id               uuid         PRIMARY KEY,
    supplier_id      varchar(16)  NOT NULL REFERENCES supplier (id),
    previous_score   int          NOT NULL CHECK (previous_score BETWEEN 0 AND 100),
    new_score        int          NOT NULL CHECK (new_score BETWEEN 0 AND 100),
    delta            int          NOT NULL,
    cause            varchar(32)  NOT NULL,
    reason           varchar(500) NOT NULL,
    -- A replayed domain event hits this constraint, which makes redelivery a no-op
    source_event_id  uuid         NOT NULL UNIQUE,
    created_at       timestamptz  NOT NULL
);

CREATE INDEX trust_score_change_supplier_idx ON trust_score_change (supplier_id, created_at DESC);
