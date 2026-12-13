package com.ethicalsource.provenance.asset;

import static com.ethicalsource.provenance.asset.AssetFlows.body;
import static com.ethicalsource.provenance.asset.AssetFlows.createBody;
import static com.ethicalsource.provenance.asset.AssetFlows.post;
import static org.assertj.core.api.Assertions.assertThat;

import com.ethicalsource.provenance.ProvenanceIT;
import java.util.ArrayList;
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

class IdempotencyIT extends ProvenanceIT {

    @BeforeEach
    void stubSuppliers() {
        stubEligible("SUP-001");
        stubEligible("SUP-002");
    }

    @Autowired JdbcClient jdbc;

    private MvcResult create(String sup, Map<String, ?> b) throws Exception {
        return post(mvc, json, supplier(sup), "/api/provenance/assets", b);
    }

    private long rows(String actor, UUID requestId) {
        return jdbc.sql("SELECT count(*) FROM ledger_event WHERE actor_supplier_id = :a AND request_id = :r")
                .param("a", actor).param("r", requestId).query(Long.class).single();
    }

    @Test
    void sameRequestReplaysOriginalResult() throws Exception {
        UUID rid = UUID.randomUUID();
        var b = createBody(rid, 5);
        MvcResult first = create("SUP-001", b);
        MvcResult second = create("SUP-001", b);

        assertThat(first.getResponse().getStatus()).isEqualTo(201);
        assertThat(second.getResponse().getStatus()).isEqualTo(200);
        var f = body(json, first);
        var s = body(json, second);
        assertThat(s.get("replayed").asBoolean()).isTrue();
        assertThat(s.get("eventId")).isEqualTo(f.get("eventId"));
        assertThat(s.get("assets").get(0).get("id")).isEqualTo(f.get("assets").get(0).get("id"));
        assertThat(rows("SUP-001", rid)).isEqualTo(1);
    }

    @Test
    void replayByAFormerHolderHidesCurrentCustody() throws Exception {
        UUID rid = UUID.randomUUID();
        var b = createBody(rid, 5);
        String id = body(json, create("SUP-001", b)).get("assets").get(0).get("id").asString();
        AssetFlows.ship(mvc, json, supplier("SUP-001"), id, "SUP-002");
        AssetFlows.receive(mvc, json, supplier("SUP-002"), id);

        var replayed = body(json, create("SUP-001", b)).get("assets").get(0);

        assertThat(replayed.get("id").asString()).isEqualTo(id);
        assertThat(replayed.get("holderSupplierId").isNull()).isTrue();
        assertThat(replayed.get("consignedTo").isNull()).isTrue();
    }

    @Test
    void sameIdDifferentBodyIsConflict() throws Exception {
        UUID rid = UUID.randomUUID();
        var b = createBody(rid, 5);
        create("SUP-001", b);
        var changed = new java.util.HashMap<>(b);
        changed.put("quantity", 6);

        MvcResult r = create("SUP-001", changed);
        assertThat(r.getResponse().getStatus()).isEqualTo(409);
        assertThat(r.getResponse().getContentAsString()).contains("request-id-reused");
    }

    @Test
    void requestIdsAreScopedPerSupplier() throws Exception {
        UUID rid = UUID.randomUUID();
        assertThat(create("SUP-001", createBody(rid, 5)).getResponse().getStatus()).isEqualTo(201);
        assertThat(create("SUP-002", createBody(rid, 5)).getResponse().getStatus()).isEqualTo(201);
    }

    @Test
    void concurrentIdenticalRequestsRecordOneEvent() throws Exception {
        int threads = 8;
        UUID rid = UUID.randomUUID();
        var b = createBody(rid, 5);
        var start = new CountDownLatch(1);
        ExecutorService pool = Executors.newFixedThreadPool(threads);
        try {
            List<Future<MvcResult>> futures = new ArrayList<>();
            for (int i = 0; i < threads; i++) {
                futures.add(pool.submit(() -> {
                    start.await();
                    return create("SUP-001", b);
                }));
            }
            start.countDown();
            var eventIds = new java.util.HashSet<String>();
            int created = 0;
            for (var f : futures) {
                MvcResult r = f.get();
                assertThat(r.getResponse().getStatus()).isIn(200, 201);
                created += r.getResponse().getStatus() == 201 ? 1 : 0;
                eventIds.add(body(json, r).get("eventId").asString());
            }
            assertThat(eventIds).hasSize(1);
            assertThat(created).isEqualTo(1);
            assertThat(rows("SUP-001", rid)).isEqualTo(1);
        } finally {
            pool.shutdownNow();
        }
    }

    private String newAsset(String sup) throws Exception {
        return body(json, create(sup, createBody(UUID.randomUUID(), 5))).get("assets").get(0).get("id").asString();
    }

    private MvcResult shipWith(String sup, String id, UUID rid, String to, String site) throws Exception {
        return post(mvc, json, supplier(sup), "/api/provenance/assets/" + id + "/shipments",
                Map.of("requestId", rid.toString(), "to", to, "siteId", site));
    }

    private MvcResult receiveWith(String sup, String id, UUID rid, String site) throws Exception {
        return post(mvc, json, supplier(sup), "/api/provenance/assets/" + id + "/receipt",
                Map.of("requestId", rid.toString(), "siteId", site));
    }

    private MvcResult cancelWith(String sup, String id, UUID rid) throws Exception {
        return post(mvc, json, supplier(sup), "/api/provenance/assets/" + id + "/shipments/cancel",
                Map.of("requestId", rid.toString(), "reason", "wrong recipient"));
    }

    private void assertReplayed(MvcResult first, MvcResult second, String actor, UUID rid) throws Exception {
        assertThat(first.getResponse().getStatus()).isEqualTo(200);
        assertThat(second.getResponse().getStatus()).isEqualTo(200);
        var s = body(json, second);
        assertThat(s.get("replayed").asBoolean()).isTrue();
        assertThat(s.get("eventId")).isEqualTo(body(json, first).get("eventId"));
        assertThat(rows(actor, rid)).isEqualTo(1);
    }

    @Test
    void shipReplays() throws Exception {
        String id = newAsset("SUP-001");
        UUID rid = UUID.randomUUID();
        String site = UUID.randomUUID().toString();
        assertReplayed(shipWith("SUP-001", id, rid, "SUP-002", site), shipWith("SUP-001", id, rid, "SUP-002", site),
                "SUP-001", rid);
    }

    @Test
    void receiveReplays() throws Exception {
        String id = newAsset("SUP-001");
        shipWith("SUP-001", id, UUID.randomUUID(), "SUP-002", UUID.randomUUID().toString());
        UUID rid = UUID.randomUUID();
        String site = UUID.randomUUID().toString();
        assertReplayed(receiveWith("SUP-002", id, rid, site), receiveWith("SUP-002", id, rid, site), "SUP-002", rid);
    }

    @Test
    void cancelReplays() throws Exception {
        String id = newAsset("SUP-001");
        shipWith("SUP-001", id, UUID.randomUUID(), "SUP-002", UUID.randomUUID().toString());
        UUID rid = UUID.randomUUID();
        assertReplayed(cancelWith("SUP-001", id, rid), cancelWith("SUP-001", id, rid), "SUP-001", rid);
    }

    @Test
    void concurrentIdenticalShipsRecordOneEvent() throws Exception {
        int threads = 8;
        String id = newAsset("SUP-001");
        UUID rid = UUID.randomUUID();
        String site = UUID.randomUUID().toString();
        var start = new CountDownLatch(1);
        ExecutorService pool = Executors.newFixedThreadPool(threads);
        try {
            List<Future<MvcResult>> futures = new ArrayList<>();
            for (int i = 0; i < threads; i++) {
                futures.add(pool.submit(() -> {
                    start.await();
                    return shipWith("SUP-001", id, rid, "SUP-002", site);
                }));
            }
            start.countDown();
            var eventIds = new java.util.HashSet<String>();
            for (var f : futures) {
                MvcResult r = f.get();
                assertThat(r.getResponse().getStatus()).as(r.getResponse().getContentAsString()).isEqualTo(200);
                eventIds.add(body(json, r).get("eventId").asString());
            }
            assertThat(eventIds).hasSize(1);
            assertThat(rows("SUP-001", rid)).isEqualTo(1);
        } finally {
            pool.shutdownNow();
        }
    }
}
