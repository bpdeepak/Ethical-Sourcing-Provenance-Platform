package com.ethicalsource.provenance.ledger;

import static com.ethicalsource.provenance.asset.AssetFlows.create;
import static com.ethicalsource.provenance.asset.AssetFlows.transform;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;

import com.ethicalsource.provenance.ProvenanceIT;
import com.ethicalsource.provenance.lineage.LineageFixtures;
import com.ethicalsource.provenance.lineage.LineageQueries;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

class ChainVerifierIT extends ProvenanceIT {

    @Autowired ChainVerifier verifier;
    @Autowired JdbcClient jdbc;
    @Autowired PlatformTransactionManager tx;
    @Autowired LineageQueries lineage;

    private record Chain(UUID c1, UUID c2, UUID yarn, UUID fabric, UUID garment) {}

    @BeforeEach
    void stub() {
        stubEligible("SUP-C1");
    }

    private Chain chain() throws Exception {
        String c1 = create(mvc, json, supplier("SUP-C1"), "cotton");
        String c2 = create(mvc, json, supplier("SUP-C1"), "cotton");
        String yarn = transform(mvc, json, supplier("SUP-C1"), List.of(c1, c2), "YARN").getFirst();
        String fabric = transform(mvc, json, supplier("SUP-C1"), List.of(yarn), "FABRIC").getFirst();
        String garment = transform(mvc, json, supplier("SUP-C1"), List.of(fabric), "SHIRT").getFirst();
        return new Chain(UUID.fromString(c1), UUID.fromString(c2), UUID.fromString(yarn), UUID.fromString(fabric),
                UUID.fromString(garment));
    }

    private UUID transformEventOf(UUID outputAsset) {
        return jdbc.sql("SELECT event_id FROM ledger_event_asset WHERE asset_id = :a AND role = 'OUTPUT'")
                .param("a", outputAsset).query(UUID.class).single();
    }

    private void tampering(Runnable change) {
        jdbc.sql("ALTER TABLE ledger_event DISABLE TRIGGER USER").update();
        try {
            change.run();
        } finally {
            jdbc.sql("ALTER TABLE ledger_event ENABLE TRIGGER USER").update();
        }
    }

    @Test
    void untouchedChainIsValid() throws Exception {
        Chain c = chain();

        VerifyResult r = verifier.verify(c.garment());

        assertThat(r.valid()).isTrue();
        assertThat(r.eventsChecked()).isEqualTo(5);
        assertThat(r.firstBroken()).isNull();
    }

    @Test
    void editedPayloadIsAHashMismatchOnThatEvent() throws Exception {
        Chain c = chain();
        UUID yarnEvent = transformEventOf(c.yarn());

        tampering(() -> jdbc.sql("""
                UPDATE ledger_event SET payload = jsonb_set(payload, '{outputs,0,quantity}', '"999"')
                WHERE id = :id""").param("id", yarnEvent).update());
        VerifyResult r = verifier.verify(c.garment());

        assertThat(r.valid()).isFalse();
        assertThat(r.firstBroken().eventId()).isEqualTo(yarnEvent);
        assertThat(r.firstBroken().reason()).isEqualTo("HASH_MISMATCH");
    }

    @Test
    void numberInStoredPayloadIsReportedNotThrown() throws Exception {
        Chain c = chain();
        UUID yarnEvent = transformEventOf(c.yarn());

        tampering(() -> jdbc.sql("""
                UPDATE ledger_event SET payload = jsonb_set(payload, '{outputs,0,quantity}', '999')
                WHERE id = :id""").param("id", yarnEvent).update());
        VerifyResult r = verifier.verify(c.garment());

        assertThat(r.firstBroken().eventId()).isEqualTo(yarnEvent);
        assertThat(r.firstBroken().reason()).isEqualTo("HASH_MISMATCH");
    }

    @Test
    void replacedPrevHashIsAPrevHashMismatch() throws Exception {
        Chain c = chain();
        UUID fabricEvent = transformEventOf(c.fabric());

        tampering(() -> jdbc.sql("UPDATE ledger_event SET prev_hashes = ARRAY[repeat('0', 64)] WHERE id = :id")
                .param("id", fabricEvent).update());
        VerifyResult r = verifier.verify(c.garment());

        assertThat(r.valid()).isFalse();
        assertThat(r.firstBroken().eventId()).isEqualTo(fabricEvent);
        assertThat(r.firstBroken().reason()).isEqualTo("PREV_HASH_MISMATCH");
    }

    @Test
    void wrongHeadHashIsAHeadMismatch() throws Exception {
        Chain c = chain();

        jdbc.sql("UPDATE asset SET head_hash = repeat('a', 64) WHERE id = :id").param("id", c.garment()).update();
        VerifyResult r = verifier.verify(c.garment());

        assertThat(r.valid()).isFalse();
        assertThat(r.firstBroken().reason()).isEqualTo("HEAD_MISMATCH");
    }

    @Test
    void verifyStaysValidWhileTheChainIsBeingWritten() throws Exception {
        stubEligible("SUP-C2");
        Chain c = chain();
        String garment = c.garment().toString();
        var writer = java.util.concurrent.Executors.newSingleThreadExecutor();
        var verifiers = java.util.concurrent.Executors.newFixedThreadPool(4);
        try {
            var writes = writer.submit(() -> {
                for (int i = 0; i < 10; i++) {
                    com.ethicalsource.provenance.asset.AssetFlows.ship(mvc, json, supplier("SUP-C1"), garment, "SUP-C2");
                    com.ethicalsource.provenance.asset.AssetFlows.receive(mvc, json, supplier("SUP-C2"), garment);
                    com.ethicalsource.provenance.asset.AssetFlows.ship(mvc, json, supplier("SUP-C2"), garment, "SUP-C1");
                    com.ethicalsource.provenance.asset.AssetFlows.receive(mvc, json, supplier("SUP-C1"), garment);
                }
                return null;
            });
            var results = new java.util.ArrayList<java.util.concurrent.Future<VerifyResult>>();
            for (int i = 0; i < 20; i++) {
                results.add(verifiers.submit(() -> verifier.verify(c.garment())));
            }
            for (var f : results) {
                assertThat(f.get().valid()).isTrue();
            }
            writes.get();
            assertThat(verifier.verify(c.garment()).valid()).isTrue();
        } finally {
            writer.shutdownNow();
            verifiers.shutdownNow();
        }
    }

    @Test
    void verifyTimeoutIs503NotServerError() throws Exception {
        UUID leaf = LineageFixtures.denseLayers(jdbc, LineageFixtures.TIMEOUT_LAYERS);

        MvcResult result = new TransactionTemplate(tx).execute(s -> {
            lineage.limitStatementTime(LineageFixtures.FORCED_TIMEOUT);
            // The request joins this thread's tx, so its own lookups run under the same bound.
            s.setRollbackOnly();
            try {
                return mvc.perform(get("/api/provenance/assets/" + leaf + "/verify").with(officer())).andReturn();
            } catch (Exception e) {
                throw new IllegalStateException(e);
            }
        });

        assertThat(result.getResponse().getStatus()).isEqualTo(503);
        assertThat(result.getResponse().getHeader("Retry-After")).isEqualTo("5");
        assertThat(result.getResponse().getContentAsString()).contains("trace-timeout");
    }
}
