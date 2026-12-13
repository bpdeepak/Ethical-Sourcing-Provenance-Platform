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
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.web.servlet.MvcResult;

class IdempotencyIT extends ProvenanceIT {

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
}
