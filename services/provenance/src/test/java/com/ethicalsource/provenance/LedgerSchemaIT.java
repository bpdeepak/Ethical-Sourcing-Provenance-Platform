package com.ethicalsource.provenance;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.UUID;
import java.util.stream.Stream;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.simple.JdbcClient;

class LedgerSchemaIT extends ProvenanceIT {

    private static final String HASH = "a".repeat(64);

    @Autowired JdbcClient jdbc;

    private UUID assetId;
    private UUID eventId;

    @BeforeEach
    void insertRows() {
        assetId = UUID.randomUUID();
        eventId = UUID.randomUUID();
        insertAsset(assetId, "AVAILABLE", null);
        jdbc.sql("""
                INSERT INTO ledger_event (id, request_id, request_hash, type, actor_supplier_id, actor_user,
                    occurred_at, payload, prev_hashes, hash)
                VALUES (:id, :req, :h, 'MINT', 'SUP-1', 'user-1', now(), '{}'::jsonb, ARRAY[]::text[], :hash)""")
                .param("id", eventId).param("req", UUID.randomUUID()).param("h", HASH)
                .param("hash", UUID.randomUUID().toString().replace("-", "").repeat(2)).update();
        jdbc.sql("INSERT INTO ledger_event_asset (event_id, asset_id, role) VALUES (:e, :a, 'OUTPUT')")
                .param("e", eventId).param("a", assetId).update();
        jdbc.sql("INSERT INTO lineage_edge (parent_asset_id, child_asset_id, event_id) VALUES (:a, :a, :e)")
                .param("e", eventId).param("a", assetId).update();
    }

    private void insertAsset(UUID id, String status, String consignedTo) {
        jdbc.sql("""
                INSERT INTO asset (id, material, quantity, unit, holder_supplier_id, site_id, status, consigned_to,
                    head_hash, created_at, version)
                VALUES (:id, 'COTTON', 1.000, 'kg', 'SUP-1', :site, :status, :to, :h, now(), 0)""")
                .param("id", id).param("site", UUID.randomUUID()).param("status", status).param("to", consignedTo)
                .param("h", HASH).update();
    }

    static Stream<String> ledgerTables() {
        return Stream.of("ledger_event", "ledger_event_asset", "lineage_edge");
    }

    @ParameterizedTest
    @MethodSource("ledgerTables")
    void updateIsRejected(String table) {
        var column = table.equals("ledger_event") ? "actor_user" : table.equals("lineage_edge") ? "event_id" : "role";
        var value = table.equals("ledger_event") ? "'x'" : table.equals("lineage_edge") ? "event_id" : "'INPUT'";
        assertThatThrownBy(() -> jdbc.sql("UPDATE " + table + " SET " + column + " = " + value).update())
                .hasMessageContaining("append-only");
    }

    @ParameterizedTest
    @MethodSource("ledgerTables")
    void deleteIsRejected(String table) {
        assertThatThrownBy(() -> jdbc.sql("DELETE FROM " + table).update()).hasMessageContaining("append-only");
    }

    @ParameterizedTest
    @MethodSource("ledgerTables")
    void truncateIsRejected(String table) {
        assertThatThrownBy(() -> jdbc.sql("TRUNCATE " + table + " CASCADE").update())
                .hasMessageContaining("append-only");
    }

    @Test
    void inTransitAssetNeedsAConsignee() {
        assertThatThrownBy(() -> insertAsset(UUID.randomUUID(), "IN_TRANSIT", null))
                .hasMessageContaining("asset_in_transit_has_consignee");
        insertAsset(UUID.randomUUID(), "IN_TRANSIT", "SUP-2");
        assertThat(jdbc.sql("SELECT count(*) FROM asset WHERE status = 'IN_TRANSIT'").query(Long.class).single())
                .isPositive();
    }
}
