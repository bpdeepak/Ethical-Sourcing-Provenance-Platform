package com.ethicalsource.provenance.asset;

import static com.ethicalsource.provenance.asset.AssetFlows.body;
import static com.ethicalsource.provenance.asset.AssetFlows.createBody;
import static com.ethicalsource.provenance.asset.AssetFlows.post;
import static org.assertj.core.api.Assertions.assertThat;

import com.ethicalsource.provenance.ProvenanceIT;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.web.servlet.MvcResult;

class ShipReceiveRaceIT extends ProvenanceIT {

    @BeforeEach
    void stubSuppliers() {
        stubEligible("SUP-001");
        stubEligible("SUP-002");
    }

    @Autowired JdbcClient jdbc;

    @Test
    void cancelAndReceiveRaceHasExactlyOneWinnerAndAChain() throws Exception {
        ExecutorService pool = Executors.newFixedThreadPool(2);
        try {
            for (int round = 0; round < 20; round++) {
                String id = body(json, post(mvc, json, supplier("SUP-001"), "/api/provenance/assets",
                        createBody(UUID.randomUUID(), 3))).get("assets").get(0).get("id").asString();
                post(mvc, json, supplier("SUP-001"), "/api/provenance/assets/" + id + "/shipments",
                        Map.of("requestId", UUID.randomUUID().toString(), "to", "SUP-002",
                                "siteId", UUID.randomUUID().toString()));

                var start = new CountDownLatch(1);
                Future<MvcResult> cancel = pool.submit(() -> {
                    start.await();
                    return post(mvc, json, supplier("SUP-001"), "/api/provenance/assets/" + id + "/shipments/cancel",
                            Map.of("requestId", UUID.randomUUID().toString(), "reason", "race"));
                });
                Future<MvcResult> receive = pool.submit(() -> {
                    start.await();
                    return post(mvc, json, supplier("SUP-002"), "/api/provenance/assets/" + id + "/receipt",
                            Map.of("requestId", UUID.randomUUID().toString(), "siteId", UUID.randomUUID().toString()));
                });
                start.countDown();

                List<Integer> statuses = List.of(cancel.get().getResponse().getStatus(),
                        receive.get().getResponse().getStatus());
                // A receiver that loses to the cancel can no longer see the asset, so it gets 404 not 409.
                assertThat(statuses).containsOnlyOnce(200).allMatch(c -> c == 200 || c == 404 || c == 409);
                assertChain(UUID.fromString(id));
            }
        } finally {
            pool.shutdownNow();
        }
    }

    private void assertChain(UUID assetId) {
        var events = jdbc.sql("""
                SELECT e.hash, e.prev_hashes FROM ledger_event e JOIN ledger_event_asset ea ON ea.event_id = e.id
                WHERE ea.asset_id = :a ORDER BY e.seq""").param("a", assetId)
                .query((rs, i) -> Map.entry(rs.getString("hash").strip(),
                        List.of((String[]) rs.getArray("prev_hashes").getArray())))
                .list();
        assertThat(events).hasSize(3);
        assertThat(events.getFirst().getValue()).isEmpty();
        for (int i = 1; i < events.size(); i++) {
            assertThat(events.get(i).getValue()).containsExactly(events.get(i - 1).getKey());
        }
    }
}
