package com.ethicalsource.provenance.ledger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.ethicalsource.provenance.ProvenanceIT;
import com.ethicalsource.provenance.asset.Asset;
import com.ethicalsource.provenance.asset.AssetRepository;
import com.ethicalsource.provenance.asset.MeasureUnit;
import com.ethicalsource.provenance.ledger.HashedEvent.AssetRef;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.transaction.IllegalTransactionStateException;
import org.springframework.transaction.support.TransactionTemplate;

class LedgerAppenderIT extends ProvenanceIT {

    @Autowired LedgerAppender appender;
    @Autowired AssetRepository assets;
    @Autowired JdbcClient jdbc;
    @Autowired TransactionTemplate tx;

    private UUID newAsset() {
        UUID id = UUID.randomUUID();
        Asset a = Asset.create(id, "COTTON", BigDecimal.TEN, MeasureUnit.KG, "SUP-A", UUID.randomUUID(),
                Instant.now());
        a.advanceHead("0".repeat(64));
        assets.save(a);
        return id;
    }

    private LedgerEntry entry(UUID in1, UUID in2, UUID out, UUID eventId) {
        String hash = (UUID.randomUUID().toString() + UUID.randomUUID()).replace("-", "").substring(0, 64);
        var event = new HashedEvent(eventId, UUID.randomUUID(), LedgerType.TRANSFORM, "SUP-A", null, Instant.now(),
                List.of(new AssetRef(in1, AssetRole.INPUT), new AssetRef(in2, AssetRole.INPUT),
                        new AssetRef(out, AssetRole.OUTPUT)),
                Map.of("note", "x"), List.of("b".repeat(64), "a".repeat(64)));
        return new LedgerEntry(event, hash, "c".repeat(64), "user-1",
                List.of(new LedgerEntry.Edge(in1, out), new LedgerEntry.Edge(in2, out)));
    }

    @Test
    void appendWritesEventAssetsAndEdges() {
        UUID in1 = newAsset(), in2 = newAsset(), out = newAsset();
        UUID eventId = UUID.randomUUID();
        tx.executeWithoutResult(s -> appender.append(entry(in1, in2, out, eventId)));

        var roles = jdbc.sql("SELECT asset_id, role FROM ledger_event_asset WHERE event_id = :e")
                .param("e", eventId).query((rs, i) -> rs.getString("role") + rs.getObject("asset_id")).list();
        assertThat(roles).containsExactlyInAnyOrder("INPUT" + in1, "INPUT" + in2, "OUTPUT" + out);
        assertThat(jdbc.sql("SELECT count(*) FROM lineage_edge WHERE event_id = :e").param("e", eventId)
                .query(Long.class).single()).isEqualTo(2);
        List<String> prev = jdbc.sql("SELECT array_to_string(prev_hashes, ',') FROM ledger_event WHERE id = :e")
                .param("e", eventId).query(String.class).single().lines().toList().stream()
                .flatMap(l -> java.util.Arrays.stream(l.split(","))).toList();
        assertThat(prev).containsExactly("b".repeat(64), "a".repeat(64));
        assertThat(jdbc.sql("SELECT payload->>'note' FROM ledger_event WHERE id = :e").param("e", eventId)
                .query(String.class).single()).isEqualTo("x");
    }

    @Test
    void seqIncreases() {
        UUID e1 = UUID.randomUUID(), e2 = UUID.randomUUID();
        tx.executeWithoutResult(s -> {
            appender.append(entry(newAsset(), newAsset(), newAsset(), e1));
            appender.append(entry(newAsset(), newAsset(), newAsset(), e2));
        });
        long s1 = jdbc.sql("SELECT seq FROM ledger_event WHERE id = :e").param("e", e1).query(Long.class).single();
        long s2 = jdbc.sql("SELECT seq FROM ledger_event WHERE id = :e").param("e", e2).query(Long.class).single();
        assertThat(s2).isGreaterThan(s1);
    }

    @Test
    void appendOutsideTransactionFails() {
        var entry = entry(UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID());
        assertThatThrownBy(() -> appender.append(entry)).isInstanceOf(IllegalTransactionStateException.class);
    }
}
