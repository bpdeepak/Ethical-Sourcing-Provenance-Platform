CREATE TABLE asset (
    id                 uuid PRIMARY KEY,
    material           varchar(32)    NOT NULL,
    quantity           numeric(18, 3) NOT NULL CHECK (quantity > 0),
    unit               varchar(8)     NOT NULL,
    holder_supplier_id varchar(16)    NOT NULL,
    site_id            uuid           NOT NULL,
    status             varchar(16)    NOT NULL,
    consigned_to       varchar(16),
    head_hash          char(64)       NOT NULL,
    created_at         timestamptz    NOT NULL,
    version            bigint         NOT NULL DEFAULT 0,
    CONSTRAINT asset_in_transit_has_consignee CHECK (status <> 'IN_TRANSIT' OR consigned_to IS NOT NULL)
);
CREATE INDEX asset_holder_idx ON asset (holder_supplier_id);
CREATE INDEX asset_consigned_to_idx ON asset (consigned_to);
CREATE INDEX asset_status_material_idx ON asset (status, material);

CREATE TABLE ledger_event (
    id                uuid PRIMARY KEY,
    seq               bigint GENERATED ALWAYS AS IDENTITY UNIQUE,
    request_id        uuid         NOT NULL,
    request_hash      char(64)     NOT NULL,
    type              varchar(24)  NOT NULL,
    actor_supplier_id varchar(16)  NOT NULL,
    actor_user        varchar(100) NOT NULL,
    site_id           uuid,
    occurred_at       timestamptz  NOT NULL,
    payload           jsonb        NOT NULL,
    prev_hashes       text[]       NOT NULL,
    hash              char(64)     NOT NULL UNIQUE,
    UNIQUE (actor_supplier_id, request_id)
);

CREATE TABLE ledger_event_asset (
    event_id uuid       NOT NULL REFERENCES ledger_event (id),
    asset_id uuid       NOT NULL REFERENCES asset (id),
    role     varchar(8) NOT NULL,
    PRIMARY KEY (event_id, asset_id)
);
CREATE INDEX ledger_event_asset_asset_idx ON ledger_event_asset (asset_id, event_id);

CREATE TABLE lineage_edge (
    parent_asset_id uuid NOT NULL REFERENCES asset (id),
    child_asset_id  uuid NOT NULL REFERENCES asset (id),
    event_id        uuid NOT NULL REFERENCES ledger_event (id),
    PRIMARY KEY (parent_asset_id, child_asset_id)
);
CREATE INDEX lineage_edge_child_idx ON lineage_edge (child_asset_id);

-- A TRUNCATE trigger binds the owning app role, which a REVOKE would not.
CREATE FUNCTION forbid_ledger_change() RETURNS trigger AS $$
BEGIN
    RAISE EXCEPTION 'ledger is append-only';
END;
$$ LANGUAGE plpgsql;

CREATE TRIGGER ledger_event_no_change BEFORE UPDATE OR DELETE ON ledger_event
    FOR EACH ROW EXECUTE FUNCTION forbid_ledger_change();
CREATE TRIGGER ledger_event_no_truncate BEFORE TRUNCATE ON ledger_event
    FOR EACH STATEMENT EXECUTE FUNCTION forbid_ledger_change();
CREATE TRIGGER ledger_event_asset_no_change BEFORE UPDATE OR DELETE ON ledger_event_asset
    FOR EACH ROW EXECUTE FUNCTION forbid_ledger_change();
CREATE TRIGGER ledger_event_asset_no_truncate BEFORE TRUNCATE ON ledger_event_asset
    FOR EACH STATEMENT EXECUTE FUNCTION forbid_ledger_change();
CREATE TRIGGER lineage_edge_no_change BEFORE UPDATE OR DELETE ON lineage_edge
    FOR EACH ROW EXECUTE FUNCTION forbid_ledger_change();
CREATE TRIGGER lineage_edge_no_truncate BEFORE TRUNCATE ON lineage_edge
    FOR EACH STATEMENT EXECUTE FUNCTION forbid_ledger_change();
