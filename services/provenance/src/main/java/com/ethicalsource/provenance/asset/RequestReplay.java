package com.ethicalsource.provenance.asset;

import com.ethicalsource.platform.web.ConflictException;
import com.ethicalsource.provenance.ledger.AssetRole;
import com.ethicalsource.provenance.ledger.LedgerType;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

/** Rebuilds an already-recorded request's result from current asset rows, hiding custody the actor no longer has. */
@Component
class RequestReplay {

    private record Stored(UUID id, LedgerType type, String hash, String requestHash) {}

    private final JdbcClient jdbc;

    RequestReplay(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    Optional<LedgerWriteResult> find(String actor, UUID requestId, String requestHash) {
        return jdbc.sql("""
                SELECT id, type, hash, request_hash FROM ledger_event
                WHERE actor_supplier_id = :actor AND request_id = :requestId""")
                .param("actor", actor).param("requestId", requestId)
                .query((rs, i) -> new Stored(rs.getObject("id", UUID.class), LedgerType.valueOf(rs.getString("type")),
                        rs.getString("hash"), rs.getString("request_hash").strip()))
                .optional()
                .map(stored -> {
                    if (!stored.requestHash().equals(requestHash)) {
                        throw new ConflictException("request-id-reused",
                                "requestId " + requestId + " was already used for a different request");
                    }
                    return new LedgerWriteResult(stored.id(), stored.type(), stored.hash(), true,
                            assets(stored.id(), actor));
                });
    }

    private List<AssetView> assets(UUID eventId, String actor) {
        return jdbc.sql("""
                SELECT a.id, ea.role, a.material, a.quantity, a.unit, a.status, a.holder_supplier_id, a.consigned_to
                FROM ledger_event_asset ea JOIN asset a ON a.id = ea.asset_id
                JOIN ledger_event ev ON ev.id = ea.event_id
                LEFT JOIN LATERAL (SELECT t.ord FROM jsonb_array_elements(ev.payload -> 'outputs')
                    WITH ORDINALITY AS t(o, ord) WHERE (t.o ->> 'assetId')::uuid = a.id) pos ON true
                WHERE ea.event_id = :e ORDER BY ea.role, pos.ord, a.id""")
                .param("e", eventId)
                .query((rs, i) -> {
                    String holder = rs.getString("holder_supplier_id");
                    String consignee = rs.getString("consigned_to");
                    // same rule as AssetQueries.get: a former holder must not learn where the asset went
                    boolean seesCustody = actor.equals(holder) || actor.equals(consignee);
                    return new AssetView(rs.getObject("id", UUID.class), AssetRole.valueOf(rs.getString("role")),
                            rs.getString("material"), rs.getBigDecimal("quantity"), rs.getString("unit"),
                            AssetStatus.valueOf(rs.getString("status")), seesCustody ? holder : null,
                            seesCustody ? consignee : null);
                })
                .list();
    }
}
