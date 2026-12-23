package com.ethicalsource.provenance.lineage;

import static com.ethicalsource.provenance.asset.AssetFlows.create;
import static com.ethicalsource.provenance.asset.AssetFlows.transform;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.ethicalsource.provenance.ProvenanceIT;
import com.ethicalsource.provenance.asset.AssetFlows;
import com.ethicalsource.provenance.lineage.LineageGraph.Node;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Collectors;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

class LineageQueriesIT extends ProvenanceIT {

    @Autowired LineageQueries lineage;
    @Autowired org.springframework.jdbc.core.simple.JdbcClient jdbc;
    @Autowired PlatformTransactionManager tx;

    @BeforeEach
    void stub() {
        stubEligible("SUP-L1");
    }

    private static Map<UUID, Integer> depths(LineageGraph g) {
        return g.nodes().stream().collect(Collectors.toMap(Node::id, Node::depth));
    }

    @Test
    void backTraceReachesBothCottonsAtTheRightDepths() throws Exception {
        String c1 = create(mvc, json, supplier("SUP-L1"), "cotton");
        String c2 = create(mvc, json, supplier("SUP-L1"), "cotton");
        String yarn = transform(mvc, json, supplier("SUP-L1"), List.of(c1, c2), "YARN").getFirst();
        String fabric = transform(mvc, json, supplier("SUP-L1"), List.of(yarn), "FABRIC").getFirst();
        String garment = transform(mvc, json, supplier("SUP-L1"), List.of(fabric), "SHIRT", "SHIRT", "SHIRT").getFirst();

        LineageGraph g = lineage.trace(UUID.fromString(garment), TraceDirection.BACK, 50);

        assertThat(depths(g)).containsOnly(
                Map.entry(UUID.fromString(garment), 0), Map.entry(UUID.fromString(fabric), 1),
                Map.entry(UUID.fromString(yarn), 2), Map.entry(UUID.fromString(c1), 3),
                Map.entry(UUID.fromString(c2), 3));
        assertThat(g.edges()).hasSize(4);
        assertThat(g.root()).isEqualTo(UUID.fromString(garment));
    }

    private String createAt(String supplier, UUID site) throws Exception {
        var b = Map.of("requestId", UUID.randomUUID().toString(), "material", "cotton", "quantity", 10, "unit", "kg",
                "siteId", site.toString());
        return AssetFlows.body(json, AssetFlows.post(mvc, json, supplier(supplier), "/api/provenance/assets", b))
                .get("assets").get(0).get("id").asString();
    }

    private String transformAt(String supplier, UUID site, String input, String material) throws Exception {
        var b = Map.of("requestId", UUID.randomUUID().toString(), "siteId", site.toString(), "inputs", List.of(input),
                "outputs", List.of(Map.of("material", material, "quantity", 1, "unit", "kg")));
        var r = AssetFlows.body(json, AssetFlows.post(mvc, json, supplier(supplier), "/api/provenance/transformations", b));
        for (var a : r.get("assets")) {
            if ("OUTPUT".equals(a.get("role").asString())) {
                return a.get("id").asString();
            }
        }
        throw new AssertionError("no output");
    }

    private java.time.Instant occurredAt(UUID eventId) {
        return jdbc.sql("SELECT occurred_at FROM ledger_event WHERE id = :id").param("id", eventId)
                .query((rs, i) -> rs.getObject("occurred_at", java.time.OffsetDateTime.class).toInstant()).single();
    }

    private UUID originEvent(String assetId) {
        return jdbc.sql("""
                SELECT e.id FROM ledger_event e JOIN ledger_event_asset ea ON ea.event_id = e.id
                WHERE ea.asset_id = CAST(:a AS uuid) AND ((e.type = 'CREATE' AND ea.role = 'SUBJECT') OR (e.type = 'TRANSFORM' AND ea.role = 'OUTPUT'))""")
                .param("a", assetId).query(UUID.class).single();
    }

    @Test
    void traceNodesCarryTheirOrigin() throws Exception {
        UUID s1 = UUID.randomUUID();
        UUID s2 = UUID.randomUUID();
        UUID s3 = UUID.randomUUID();
        String cotton = createAt("SUP-L1", s1);
        String yarn = transformAt("SUP-L1", s2, cotton, "YARN");
        String fabric = transformAt("SUP-L1", s3, yarn, "FABRIC");

        LineageGraph g = lineage.trace(UUID.fromString(fabric), TraceDirection.BACK, 50);

        Map<UUID, Node> byId = g.nodes().stream().collect(Collectors.toMap(Node::id, n -> n));
        Node c = byId.get(UUID.fromString(cotton));
        Node y = byId.get(UUID.fromString(yarn));
        Node f = byId.get(UUID.fromString(fabric));
        assertThat(c.originType()).isEqualTo("CREATE");
        assertThat(y.originType()).isEqualTo("TRANSFORM");
        assertThat(f.originType()).isEqualTo("TRANSFORM");
        assertThat(List.of(c.originSiteId(), y.originSiteId(), f.originSiteId())).containsExactly(s1, s2, s3);
        assertThat(c.originAt()).isEqualTo(occurredAt(originEvent(cotton)));
        assertThat(f.originAt()).isEqualTo(occurredAt(originEvent(fabric)));
        assertThat(List.of(c, y, f)).allSatisfy(n -> assertThat(n.originActorSupplierId()).isEqualTo("SUP-L1"));
    }

    @Test
    void traceEdgesCarrySiteAndTime() throws Exception {
        UUID s2 = UUID.randomUUID();
        UUID s3 = UUID.randomUUID();
        String cotton = createAt("SUP-L1", UUID.randomUUID());
        String yarn = transformAt("SUP-L1", s2, cotton, "YARN");
        String fabric = transformAt("SUP-L1", s3, yarn, "FABRIC");

        LineageGraph g = lineage.trace(UUID.fromString(fabric), TraceDirection.BACK, 50);

        assertThat(g.edges()).hasSize(2);
        var toYarn = g.edges().stream().filter(e -> e.child().equals(UUID.fromString(yarn))).findFirst().orElseThrow();
        var toFabric = g.edges().stream().filter(e -> e.child().equals(UUID.fromString(fabric))).findFirst().orElseThrow();
        assertThat(toYarn.siteId()).isEqualTo(s2);
        assertThat(toFabric.siteId()).isEqualTo(s3);
        assertThat(toYarn.recordedAt()).isEqualTo(occurredAt(originEvent(yarn)));
        assertThat(toFabric.recordedAt()).isEqualTo(occurredAt(toFabric.eventId()));
    }

    @Test
    void forwardTraceReachesAllGarments() throws Exception {
        String c1 = create(mvc, json, supplier("SUP-L1"), "cotton");
        String c2 = create(mvc, json, supplier("SUP-L1"), "cotton");
        String yarn = transform(mvc, json, supplier("SUP-L1"), List.of(c1, c2), "YARN").getFirst();
        String fabric = transform(mvc, json, supplier("SUP-L1"), List.of(yarn), "FABRIC").getFirst();
        List<String> garments = transform(mvc, json, supplier("SUP-L1"), List.of(fabric), "SHIRT", "SHIRT", "SHIRT");

        LineageGraph g = lineage.trace(UUID.fromString(c1), TraceDirection.FORWARD, 50);

        assertThat(depths(g).keySet()).containsAll(garments.stream().map(UUID::fromString).toList());
        assertThat(depths(g)).containsEntry(UUID.fromString(garments.getFirst()), 3).doesNotContainKey(
                UUID.fromString(c2));
    }

    @Test
    void maxDepthLimitsTheWalk() throws Exception {
        String c1 = create(mvc, json, supplier("SUP-L1"), "cotton");
        String yarn = transform(mvc, json, supplier("SUP-L1"), List.of(c1), "YARN").getFirst();
        String fabric = transform(mvc, json, supplier("SUP-L1"), List.of(yarn), "FABRIC").getFirst();
        String garment = transform(mvc, json, supplier("SUP-L1"), List.of(fabric), "SHIRT").getFirst();

        LineageGraph g = lineage.trace(UUID.fromString(garment), TraceDirection.BACK, 1);

        assertThat(depths(g).keySet()).containsExactlyInAnyOrder(UUID.fromString(garment), UUID.fromString(fabric));
        assertThat(g.edges()).hasSize(1);
    }

    @Test
    void diamondYieldsEachNodeOnce() throws Exception {
        String a = create(mvc, json, supplier("SUP-L1"), "cotton");
        List<String> mid = transform(mvc, json, supplier("SUP-L1"), List.of(a), "YARN", "FIBRE");
        String d = transform(mvc, json, supplier("SUP-L1"), mid, "FABRIC").getFirst();

        LineageGraph g = lineage.trace(UUID.fromString(d), TraceDirection.BACK, 50);

        assertThat(g.nodes()).hasSize(4);
        assertThat(depths(g)).containsEntry(UUID.fromString(a), 2);
        assertThat(g.edges()).hasSize(4);
        assertThat(lineage.ancestors(UUID.fromString(d))).hasSize(3).contains(UUID.fromString(a));
    }

    @Test
    void walkAboveTheNodeCapIsRejected() throws Exception {
        String c1 = create(mvc, json, supplier("SUP-L1"), "cotton");
        String c2 = create(mvc, json, supplier("SUP-L1"), "cotton");
        String yarn = transform(mvc, json, supplier("SUP-L1"), List.of(c1, c2), "YARN").getFirst();
        UUID id = UUID.fromString(yarn);

        assertThat(lineage.trace(id, TraceDirection.BACK, 50, 3).nodes()).hasSize(3);
        assertThatThrownBy(() -> lineage.trace(id, TraceDirection.BACK, 50, 2))
                .isInstanceOf(GraphTooLargeException.class);
        assertThatThrownBy(() -> lineage.ancestors(id, 2)).isInstanceOf(GraphTooLargeException.class);
        assertThat(lineage.ancestors(id, 3)).hasSize(2);
    }

    @Test
    void idSetsBeyondTheBindParameterLimitAreBoundAsOneArray() {
        UUID ev = UUID.randomUUID();
        UUID root = UUID.randomUUID();
        jdbc.sql("""
                INSERT INTO ledger_event (id, request_id, request_hash, type, actor_supplier_id, actor_user,
                    occurred_at, payload, prev_hashes, hash) VALUES (:id, :id, repeat('a',64), 'CREATE', 'SUP-BIG',
                    'u', now(), '{}', ARRAY[]::text[], md5(CAST(:id AS text)) || md5(CAST(:id AS text)))""").param("id", ev).update();
        jdbc.sql("""
                INSERT INTO asset (id, material, quantity, unit, holder_supplier_id, site_id, status, head_hash,
                    created_at) SELECT CASE WHEN n = 0 THEN CAST(:root AS uuid) ELSE md5(CAST(:root AS text) || n)::uuid END,
                    'COTTON', 1, 'kg', 'SUP-BIG', :ev, 'ACTIVE', repeat('c',64), now()
                FROM generate_series(0, 40000) n""").param("root", root).param("ev", ev).update();
        jdbc.sql("INSERT INTO ledger_event_asset (event_id, asset_id, role) SELECT :ev, id, 'SUBJECT' FROM asset WHERE site_id = :ev")
                .param("ev", ev).update();
        jdbc.sql("""
                INSERT INTO lineage_edge (parent_asset_id, child_asset_id, event_id)
                SELECT md5(CAST(:root AS text) || n)::uuid, CAST(:root AS uuid), :ev FROM generate_series(1, 40000) n""")
                .param("root", root).param("ev", ev).update();

        // Autovacuum may have analyzed only some tables by now, which can pick a plan slower than the time budget.
        jdbc.sql("ANALYZE").update();
        LineageGraph g = lineage.trace(root, TraceDirection.BACK, 5, 50_000);

        assertThat(g.nodes()).hasSize(40_001);
        assertThat(g.edges()).hasSize(40_000);
    }

    @Test
    void truncatedWalkFailsClosedEvenWithFewDistinctAssets() {
        // d <- b, d <- a, b <- a: a is reached at depths 1 and 2, so 4 rows but 3 distinct assets.
        UUID ev = UUID.randomUUID();
        UUID a = UUID.randomUUID();
        UUID b = UUID.randomUUID();
        UUID d = UUID.randomUUID();
        jdbc.sql("""
                INSERT INTO ledger_event (id, request_id, request_hash, type, actor_supplier_id, actor_user,
                    occurred_at, payload, prev_hashes, hash) VALUES (:id, :id, repeat('a',64), 'CREATE', 'SUP-DIA',
                    'u', now(), '{}', ARRAY[]::text[], md5(CAST(:id AS text)) || md5(CAST(:id AS text)))""").param("id", ev).update();
        for (UUID id : List.of(a, b, d)) {
            jdbc.sql("""
                    INSERT INTO asset (id, material, quantity, unit, holder_supplier_id, site_id, status, head_hash,
                        created_at) VALUES (:id, 'COTTON', 1, 'kg', 'SUP-DIA', :ev, 'ACTIVE', repeat('c',64), now())""")
                    .param("id", id).param("ev", ev).update();
            jdbc.sql("INSERT INTO ledger_event_asset (event_id, asset_id, role) VALUES (:e, :a, 'SUBJECT')")
                    .param("e", ev).param("a", id).update();
        }
        for (UUID[] e : List.of(new UUID[] {b, d}, new UUID[] {a, d}, new UUID[] {a, b})) {
            jdbc.sql("INSERT INTO lineage_edge (parent_asset_id, child_asset_id, event_id) VALUES (:p, :c, :e)")
                    .param("p", e[0]).param("c", e[1]).param("e", ev).update();
        }

        assertThat(lineage.trace(d, TraceDirection.BACK, 50, 4).nodes()).hasSize(3);
        assertThatThrownBy(() -> lineage.trace(d, TraceDirection.BACK, 50, 3))
                .isInstanceOf(GraphTooLargeException.class);
    }

    @Test
    void statementTimeoutIs503TraceTimeout() {
        UUID leaf = LineageFixtures.denseLayers(jdbc, LineageFixtures.TIMEOUT_LAYERS);

        assertThatThrownBy(() -> new TransactionTemplate(tx).executeWithoutResult(s -> {
            lineage.limitStatementTime(LineageFixtures.FORCED_TIMEOUT);
            lineage.trace(leaf, TraceDirection.BACK, 200);
        }))
                .isInstanceOf(TraceTimeoutException.class)
                .satisfies(e -> assertThat(((TraceTimeoutException) e).status().value()).isEqualTo(503));
    }
}
