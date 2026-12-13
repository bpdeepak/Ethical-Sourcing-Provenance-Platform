package com.ethicalsource.supplier.trust;

import com.ethicalsource.supplier.supplier.TrustCause;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/** Append-only trust_score_change table, accessed with plain SQL. */
@Repository
class TrustHistory {

    private final JdbcClient jdbc;

    TrustHistory(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    boolean existsBySourceEvent(UUID sourceEventId) {
        return jdbc.sql("SELECT EXISTS (SELECT 1 FROM trust_score_change WHERE source_event_id = :id)")
                .param("id", sourceEventId).query(Boolean.class).single();
    }

    void append(String supplierId, int previousScore, int newScore, TrustCause cause, String reason,
            UUID sourceEventId, Instant at) {
        jdbc.sql("""
                INSERT INTO trust_score_change
                    (id, supplier_id, previous_score, new_score, delta, cause, reason, source_event_id, created_at)
                VALUES (:id, :supplier, :previous, :next, :delta, :cause, :reason, :source, :at)""")
                .param("id", UUID.randomUUID()).param("supplier", supplierId)
                .param("previous", previousScore).param("next", newScore).param("delta", newScore - previousScore)
                .param("cause", cause.name()).param("reason", reason).param("source", sourceEventId)
                .param("at", Timestamp.from(at))
                .update();
    }

    List<TrustChange> newestFirst(String supplierId) {
        return jdbc.sql("""
                SELECT id, previous_score, new_score, delta, cause, reason, created_at
                FROM trust_score_change WHERE supplier_id = :supplier
                ORDER BY created_at DESC, id""")
                .param("supplier", supplierId)
                .query((rs, n) -> new TrustChange(rs.getObject("id", UUID.class), rs.getInt("previous_score"),
                        rs.getInt("new_score"), rs.getInt("delta"), TrustCause.valueOf(rs.getString("cause")),
                        rs.getString("reason"), rs.getTimestamp("created_at").toInstant()))
                .list();
    }
}
