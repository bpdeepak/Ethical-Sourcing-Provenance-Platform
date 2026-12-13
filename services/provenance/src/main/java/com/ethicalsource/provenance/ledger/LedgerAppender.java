package com.ethicalsource.provenance.ledger;

import java.sql.Array;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.util.List;
import javax.sql.DataSource;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.jdbc.datasource.DataSourceUtils;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.ObjectMapper;

/** Inserts ledger rows; callers own the transaction so state and ledger commit together. */
@Component
public class LedgerAppender {

    private final JdbcClient jdbc;
    private final ObjectMapper json;
    private final DataSource dataSource;

    LedgerAppender(JdbcClient jdbc, ObjectMapper json, DataSource dataSource) {
        this.jdbc = jdbc;
        this.json = json;
        this.dataSource = dataSource;
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public void append(LedgerEntry entry) {
        HashedEvent e = entry.event();
        jdbc.sql("""
                INSERT INTO ledger_event (id, request_id, request_hash, type, actor_supplier_id, actor_user,
                    site_id, occurred_at, payload, prev_hashes, hash)
                VALUES (:id, :requestId, :requestHash, :type, :actor, :user, :siteId, :occurredAt,
                    :payload::jsonb, :prevHashes, :hash)""")
                .param("id", e.id())
                .param("requestId", e.requestId())
                .param("requestHash", entry.requestHash())
                .param("type", e.type().name())
                .param("actor", e.actorSupplierId())
                .param("user", entry.actorUser())
                .param("siteId", e.siteId())
                .param("occurredAt", Timestamp.from(e.occurredAt()))
                .param("payload", json.writeValueAsString(e.payload()))
                .param("prevHashes", textArray(e.prevHashes()))
                .param("hash", entry.hash())
                .update();
        for (var ref : e.assets()) {
            jdbc.sql("INSERT INTO ledger_event_asset (event_id, asset_id, role) VALUES (:e, :a, :r)")
                    .param("e", e.id()).param("a", ref.id()).param("r", ref.role().name()).update();
        }
        for (var edge : entry.edges()) {
            jdbc.sql("INSERT INTO lineage_edge (parent_asset_id, child_asset_id, event_id) VALUES (:p, :c, :e)")
                    .param("p", edge.parent()).param("c", edge.child()).param("e", e.id()).update();
        }
    }

    private Array textArray(List<String> values) {
        try {
            return DataSourceUtils.getConnection(dataSource).createArrayOf("text", values.toArray());
        } catch (SQLException ex) {
            throw new IllegalStateException("Cannot build prev_hashes array", ex);
        }
    }
}
