package com.ethicalsource.provenance.lineage;

import static com.ethicalsource.provenance.asset.AssetFlows.create;
import static com.ethicalsource.provenance.asset.AssetFlows.transform;
import static org.assertj.core.api.Assertions.assertThat;

import com.ethicalsource.provenance.ProvenanceIT;
import com.ethicalsource.provenance.lineage.LineageGraph.Node;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Collectors;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

class LineageQueriesIT extends ProvenanceIT {

    @Autowired LineageQueries lineage;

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
}
