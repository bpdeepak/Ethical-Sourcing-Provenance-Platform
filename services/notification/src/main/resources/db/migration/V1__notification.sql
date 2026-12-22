CREATE TABLE notification (
    id              uuid        PRIMARY KEY,
    source_event_id uuid        NOT NULL,
    audience_type   text        NOT NULL CHECK (audience_type IN ('OFFICER', 'SUPPLIER', 'USER')),
    -- empty for officers, not null, so the unique key still catches redelivery
    audience_key    text        NOT NULL CHECK ((audience_type = 'OFFICER') = (audience_key = '')),
    kind            text        NOT NULL CHECK (kind IN ('ALERT_RAISED', 'AUDIT_ASSIGNED', 'AUDIT_SCHEDULED',
                                    'AUDIT_CLOSED', 'SUPPLIER_BANNED', 'CERTIFICATE_EXPIRING')),
    severity        text        CHECK (severity IN ('LOW', 'MEDIUM', 'HIGH', 'CRITICAL')),
    title           text        NOT NULL,
    body            text        NOT NULL,
    subject_type    text        NOT NULL,
    subject_id      text        NOT NULL,
    supplier_id     text,
    occurred_at     timestamptz NOT NULL,
    created_at      timestamptz NOT NULL,
    UNIQUE (source_event_id, audience_type, audience_key)
);
CREATE INDEX notification_by_audience ON notification (audience_type, audience_key, created_at DESC);

CREATE TABLE notification_read (
    user_id         text        NOT NULL,
    notification_id uuid        NOT NULL REFERENCES notification (id),
    read_at         timestamptz NOT NULL,
    PRIMARY KEY (user_id, notification_id)
);

CREATE TABLE preference (
    user_id       text        PRIMARY KEY,
    email_enabled boolean     NOT NULL,
    min_severity  text        NOT NULL CHECK (min_severity IN ('LOW', 'MEDIUM', 'HIGH', 'CRITICAL')),
    updated_at    timestamptz NOT NULL
);

CREATE TABLE email_job (
    notification_id uuid        PRIMARY KEY REFERENCES notification (id),
    status          text        NOT NULL DEFAULT 'PENDING' CHECK (status IN ('PENDING', 'DONE', 'FAILED')),
    attempts        integer     NOT NULL DEFAULT 0,
    next_attempt_at timestamptz NOT NULL
);
CREATE INDEX email_job_due ON email_job (next_attempt_at) WHERE status = 'PENDING';

CREATE TABLE email_sent (
    notification_id uuid        NOT NULL REFERENCES notification (id),
    user_id         text        NOT NULL,
    sent_at         timestamptz NOT NULL,
    PRIMARY KEY (notification_id, user_id)
);

CREATE TABLE action_log (
    event_id          uuid        PRIMARY KEY,
    actor_id          text        NOT NULL,
    actor_roles       text[]      NOT NULL,
    actor_supplier_id text,
    action            text        NOT NULL,
    subject_type      text        NOT NULL,
    subject_id        text        NOT NULL,
    occurred_at       timestamptz NOT NULL,
    recorded_at       timestamptz NOT NULL
);

-- A TRUNCATE trigger binds the owning app role, which a REVOKE would not.
CREATE FUNCTION forbid_action_log_change() RETURNS trigger AS $$
BEGIN
    RAISE EXCEPTION 'action log is append-only';
END;
$$ LANGUAGE plpgsql;

CREATE TRIGGER action_log_no_change BEFORE UPDATE OR DELETE ON action_log
    FOR EACH ROW EXECUTE FUNCTION forbid_action_log_change();
CREATE TRIGGER action_log_no_truncate BEFORE TRUNCATE ON action_log
    FOR EACH STATEMENT EXECUTE FUNCTION forbid_action_log_change();
