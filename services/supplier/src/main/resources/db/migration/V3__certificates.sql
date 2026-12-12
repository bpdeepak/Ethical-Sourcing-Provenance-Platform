CREATE TABLE certificate (
    id                  uuid         PRIMARY KEY,
    supplier_id         varchar(16)  NOT NULL REFERENCES supplier (id),
    standard            varchar(16)  NOT NULL,
    certificate_number  varchar(64)  NOT NULL,
    issuer              varchar(200) NOT NULL,
    materials           text[]       NOT NULL,
    valid_from          date         NOT NULL,
    valid_to            date         NOT NULL,
    status              varchar(24)  NOT NULL,
    rejection_reason    varchar(500),
    submitted_by        varchar(100) NOT NULL,
    verified_by         varchar(100),
    created_at          timestamptz  NOT NULL,
    version             bigint       NOT NULL,
    CONSTRAINT certificate_dates_chk CHECK (valid_to > valid_from)
);

CREATE INDEX certificate_supplier_id_idx ON certificate (supplier_id);
CREATE INDEX certificate_status_valid_to_idx ON certificate (status, valid_to);

-- Only live claims reserve a number, so a rejected or expired one cannot squat it
CREATE UNIQUE INDEX certificate_live_number_uq ON certificate (standard, certificate_number)
    WHERE status IN ('PENDING_VERIFICATION', 'VERIFIED');
