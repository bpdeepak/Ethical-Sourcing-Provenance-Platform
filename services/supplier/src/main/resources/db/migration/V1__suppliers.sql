CREATE SEQUENCE supplier_code_seq START 1;

CREATE TABLE supplier (
    id             varchar(16)  PRIMARY KEY,
    name           varchar(200) NOT NULL,
    country        char(2)      NOT NULL,
    contact_email  varchar(254) NOT NULL,
    status         varchar(16)  NOT NULL,
    trust_score    int          NOT NULL CHECK (trust_score BETWEEN 0 AND 100),
    banned_reason  varchar(500),
    created_at     timestamptz  NOT NULL,
    updated_at     timestamptz  NOT NULL,
    version        bigint       NOT NULL
);

CREATE TABLE site (
    id           uuid          PRIMARY KEY,
    supplier_id  varchar(16)   NOT NULL REFERENCES supplier (id) ON DELETE CASCADE,
    name         varchar(200)  NOT NULL,
    kind         varchar(16)   NOT NULL,
    latitude     numeric(9, 6) NOT NULL CHECK (latitude BETWEEN -90 AND 90),
    longitude    numeric(9, 6) NOT NULL CHECK (longitude BETWEEN -180 AND 180)
);

CREATE INDEX site_supplier_id_idx ON site (supplier_id);
