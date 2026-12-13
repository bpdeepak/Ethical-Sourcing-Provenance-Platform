package com.ethicalsource.provenance.ledger;

import com.ethicalsource.provenance.common.PgArrays;
import com.ethicalsource.provenance.ledger.HashedEvent.AssetRef;
import com.ethicalsource.provenance.ledger.VerifyResult.Broken;
import com.ethicalsource.provenance.lineage.LineageQueries;
import com.ethicalsource.provenance.lineage.TraceTimeoutException;
import java.sql.SQLException;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.jspecify.annotations.Nullable;
import org.springframework.dao.QueryTimeoutException;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.core.JacksonException;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.ObjectMapper;

/** Recomputes every event hash and link over an asset's back graph; the first break by seq wins. */
@Component
public class ChainVerifier {

    private record Stored(UUID id, long seq, String hash, List<String> prevHashes, @Nullable HashedEvent event) {}

    private final JdbcClient jdbc;
    private final ObjectMapper json;
    private final LineageQueries lineage;

    ChainVerifier(JdbcClient jdbc, ObjectMapper json, LineageQueries lineage) {
        this.jdbc = jdbc;
        this.json = json;
        this.lineage = lineage;
    }

    /** One repeatable-read snapshot, so a concurrent legitimate write cannot look like tampering. */
    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public VerifyResult verify(UUID assetId) {
        return verifyWithinBudget(assetId, null);
    }

    /** Checks only events up to maxSeq, so a former holder learns nothing about history after it let go. */
    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public VerifyResult verifyUpTo(UUID assetId, long maxSeq) {
        return verifyWithinBudget(assetId, maxSeq);
    }

    private VerifyResult verifyWithinBudget(UUID assetId, @Nullable Long maxSeq) {
        try {
            return verifyChain(assetId, maxSeq);
        } catch (QueryTimeoutException e) {
            throw new TraceTimeoutException("Verification exceeded its time budget; retry shortly");
        }
    }

    private VerifyResult verifyChain(UUID assetId, @Nullable Long maxSeq) {
        lineage.limitStatementTime();
        Set<UUID> assets = new HashSet<>(lineage.ancestors(assetId));
        assets.add(assetId);
        List<Stored> checked = load(touching(assets)).stream()
                .filter(s -> maxSeq == null || s.seq() <= maxSeq).toList();
        Set<UUID> checkedIds = new HashSet<>();
        checked.forEach(s -> checkedIds.add(s.id()));

        // Events sharing an input with the set are loaded too, so every link has its full history.
        Set<UUID> related = new HashSet<>(assets);
        refsByEvent(checkedIds).values().forEach(refs -> refs.forEach(r -> related.add(r.id())));
        List<Stored> all = load(touching(related));
        Map<UUID, List<AssetRef>> refsByEvent = refsByEvent(all.stream().map(Stored::id).collect(
                java.util.stream.Collectors.toSet()));

        Map<UUID, String> latest = new HashMap<>();
        Broken broken = null;
        for (Stored s : all) {
            List<AssetRef> refs = refsByEvent.getOrDefault(s.id(), List.of());
            if (broken == null && checkedIds.contains(s.id())) {
                broken = check(s, refs, latest);
            }
            refs.forEach(r -> latest.put(r.id(), s.hash()));
        }
        // Heads move after the cutoff, so only a full verify compares them.
        if (broken == null && maxSeq == null) {
            broken = checkHeads(assets, latest);
        }
        return new VerifyResult(broken == null, checked.size(), broken);
    }

    private @Nullable Broken check(Stored s, List<AssetRef> refs, Map<UUID, String> latest) {
        // Links first: prev_hashes is inside the hash, so a forged link would otherwise show as a hash break.
        List<String> expected = refs.stream().filter(r -> r.role() != AssetRole.OUTPUT)
                .map(r -> latest.get(r.id())).filter(h -> h != null).sorted().toList();
        if (!expected.equals(s.prevHashes().stream().sorted().toList())) {
            return new Broken(s.id(), VerifyResult.PREV_HASH_MISMATCH);
        }
        try {
            if (s.event() == null || !LedgerHasher.hash(withAssets(s.event(), refs)).equals(s.hash())) {
                return new Broken(s.id(), VerifyResult.HASH_MISMATCH);
            }
        } catch (IllegalArgumentException e) {
            return new Broken(s.id(), VerifyResult.HASH_MISMATCH);
        }
        return null;
    }

    private @Nullable Broken checkHeads(Set<UUID> assets, Map<UUID, String> latest) {
        Map<UUID, String> heads = new LinkedHashMap<>();
        jdbc.sql("SELECT id, head_hash FROM asset WHERE id IN (SELECT unnest(CAST(:ids AS uuid[])))")
                .param("ids", PgArrays.uuids(assets))
                .query((rs, i) -> heads.put(rs.getObject("id", UUID.class), rs.getString("head_hash").strip())).list();
        for (var head : heads.entrySet()) {
            String last = latest.get(head.getKey());
            if (!head.getValue().equals(last)) {
                return new Broken(lastEventOf(head.getKey()), VerifyResult.HEAD_MISMATCH);
            }
        }
        return null;
    }

    private UUID lastEventOf(UUID assetId) {
        return jdbc.sql("""
                SELECT e.id FROM ledger_event e JOIN ledger_event_asset ea ON ea.event_id = e.id
                WHERE ea.asset_id = :a ORDER BY e.seq DESC LIMIT 1""").param("a", assetId).query(UUID.class).single();
    }

    private Set<UUID> touching(Set<UUID> assets) {
        return new HashSet<>(jdbc.sql("""
                SELECT DISTINCT event_id FROM ledger_event_asset
                WHERE asset_id IN (SELECT unnest(CAST(:ids AS uuid[])))""")
                .param("ids", PgArrays.uuids(assets)).query(UUID.class).list());
    }

    private Map<UUID, List<AssetRef>> refsByEvent(Set<UUID> eventIds) {
        Map<UUID, List<AssetRef>> byEvent = new HashMap<>();
        if (eventIds.isEmpty()) {
            return byEvent;
        }
        jdbc.sql("SELECT event_id, asset_id, role FROM ledger_event_asset WHERE event_id IN (SELECT unnest(CAST(:ids AS uuid[])))")
                .param("ids", PgArrays.uuids(eventIds))
                .query((rs, i) -> byEvent.computeIfAbsent(rs.getObject("event_id", UUID.class), k -> new ArrayList<>())
                        .add(new AssetRef(rs.getObject("asset_id", UUID.class),
                                AssetRole.valueOf(rs.getString("role")))))
                .list();
        return byEvent;
    }

    private List<Stored> load(Set<UUID> eventIds) {
        if (eventIds.isEmpty()) {
            return List.of();
        }
        return jdbc.sql("""
                SELECT id, seq, request_id, type, actor_supplier_id, site_id, occurred_at, payload::text AS payload,
                    prev_hashes, hash FROM ledger_event WHERE id IN (SELECT unnest(CAST(:ids AS uuid[]))) ORDER BY seq""")
                .param("ids", PgArrays.uuids(eventIds)).query((rs, i) -> {
                    List<String> prev = prevHashes(rs.getArray("prev_hashes"));
                    HashedEvent event = null;
                    try {
                        Map<String, Object> payload = json.readValue(rs.getString("payload"), new TypeReference<>() {});
                        event = new HashedEvent(rs.getObject("id", UUID.class), rs.getObject("request_id", UUID.class),
                                LedgerType.valueOf(rs.getString("type")), rs.getString("actor_supplier_id"),
                                rs.getObject("site_id", UUID.class),
                                rs.getObject("occurred_at", OffsetDateTime.class).toInstant(), List.of(), payload, prev);
                    } catch (JacksonException | IllegalArgumentException e) {
                        // Unparseable payload or type: leave event null so the hash check reports it.
                    }
                    return new Stored(rs.getObject("id", UUID.class), rs.getLong("seq"), rs.getString("hash").strip(), prev, event);
                }).list();
    }

    private static List<String> prevHashes(java.sql.Array array) throws SQLException {
        return new ArrayList<>(List.of((String[]) array.getArray()));
    }

    private static HashedEvent withAssets(HashedEvent e, List<AssetRef> refs) {
        return new HashedEvent(e.id(), e.requestId(), e.type(), e.actorSupplierId(), e.siteId(), e.occurredAt(), refs,
                e.payload(), e.prevHashes());
    }
}
