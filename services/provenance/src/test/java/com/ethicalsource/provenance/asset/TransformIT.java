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
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.web.servlet.MvcResult;
import tools.jackson.databind.JsonNode;

class TransformIT extends ProvenanceIT {

    @BeforeEach
    void stubSuppliers() {
        stubEligible("SUP-T1");
        stubEligible("SUP-T2");
        stubEligible("SUP-T3");
        stubEligible("SUP-T4");
        stubEligible("SUP-T5");
        stubEligible("SUP-T6");
        stubEligible("SUP-T7");
        stubEligible("SUP-T8");
    }

    @Autowired JdbcClient jdbc;

    private String created(String sup) throws Exception {
        MvcResult r = post(mvc, json, supplier(sup), "/api/provenance/assets", createBody(UUID.randomUUID(), 10));
        assertThat(r.getResponse().getStatus()).isEqualTo(201);
        return body(json, r).get("assets").get(0).get("id").asString();
    }

    private static Map<String, Object> output(String material, Object quantity) {
        return Map.of("material", material, "quantity", quantity, "unit", "kg");
    }

    private static Map<String, Object> transformBody(UUID requestId, List<String> inputs, List<Map<String, Object>> outs) {
        return Map.of("requestId", requestId.toString(), "siteId", UUID.randomUUID().toString(), "inputs", inputs,
                "outputs", outs);
    }

    private MvcResult transform(String sup, Map<String, Object> b) throws Exception {
        return post(mvc, json, supplier(sup), "/api/provenance/transformations", b);
    }

    private String status(String id) {
        return jdbc.sql("SELECT status FROM asset WHERE id = :id").param("id", UUID.fromString(id))
                .query(String.class).single();
    }

    private String head(String id) {
        return jdbc.sql("SELECT head_hash FROM asset WHERE id = :id").param("id", UUID.fromString(id))
                .query(String.class).single().strip();
    }

    private int edgesFor(String inputId) {
        return jdbc.sql("SELECT count(*) FROM lineage_edge WHERE parent_asset_id = :id")
                .param("id", UUID.fromString(inputId)).query(Integer.class).single();
    }

    @Test
    void twoInputsBecomeYarnAndLeftoverWithFourEdges() throws Exception {
        String a = created("SUP-T1");
        String b = created("SUP-T1");
        List<String> headsBefore = new ArrayList<>(List.of(head(a), head(b)));
        headsBefore.sort(null);

        MvcResult r = transform("SUP-T1", transformBody(UUID.randomUUID(), List.of(b, a),
                List.of(output("yarn", 12.50), output("cotton", 7))));

        assertThat(r.getResponse().getStatus()).isEqualTo(201);
        JsonNode res = body(json, r);
        assertThat(res.get("type").asString()).isEqualTo("TRANSFORM");
        assertThat(status(a)).isEqualTo("CONSUMED");
        assertThat(status(b)).isEqualTo("CONSUMED");
        assertThat(edgesFor(a)).isEqualTo(2);
        assertThat(edgesFor(b)).isEqualTo(2);
        String[] prev = jdbc.sql("SELECT prev_hashes FROM ledger_event WHERE id = :id")
                .param("id", UUID.fromString(res.get("eventId").asString()))
                .query((rs, i) -> (String[]) rs.getArray("prev_hashes").getArray()).single();
        assertThat(List.of(prev)).containsExactlyElementsOf(headsBefore);

        List<JsonNode> outs = new ArrayList<>();
        res.get("assets").forEach(n -> {
            if (n.get("role").asString().equals("OUTPUT")) {
                outs.add(n);
            }
        });
        assertThat(outs).hasSize(2);
        assertThat(outs.get(0).get("material").asString()).isEqualTo("YARN");
        assertThat(outs.get(1).get("material").asString()).isEqualTo("COTTON");
        for (JsonNode o : outs) {
            assertThat(o.get("status").asString()).isEqualTo("ACTIVE");
            assertThat(o.get("holderSupplierId").asString()).isEqualTo("SUP-T1");
            assertThat(head(o.get("id").asString())).isEqualTo(res.get("hash").asString());
        }
        assertThat(head(a)).isEqualTo(res.get("hash").asString());
    }

    @Test
    void inputHeldBySomeoneElseIs409AndWritesNothing() throws Exception {
        String mine = created("SUP-T2");
        String theirs = created("SUP-T3");

        MvcResult r = transform("SUP-T2", transformBody(UUID.randomUUID(), List.of(mine, theirs),
                List.of(output("yarn", 5))));

        assertThat(r.getResponse().getStatus()).isEqualTo(409);
        assertThat(r.getResponse().getContentAsString()).contains("not-holder");
        assertThat(status(mine)).isEqualTo("ACTIVE");
        assertThat(status(theirs)).isEqualTo("ACTIVE");
        assertThat(edgesFor(mine)).isZero();
        assertThat(edgesFor(theirs)).isZero();
    }

    @Test
    void inTransitInputIs409NotActive() throws Exception {
        String id = created("SUP-T4");
        MvcResult shipped = post(mvc, json, supplier("SUP-T4"), "/api/provenance/assets/" + id + "/shipments",
                Map.of("requestId", UUID.randomUUID().toString(), "to", "SUP-T5",
                        "siteId", UUID.randomUUID().toString()));
        assertThat(shipped.getResponse().getStatus()).isEqualTo(200);

        MvcResult r = transform("SUP-T4", transformBody(UUID.randomUUID(), List.of(id), List.of(output("yarn", 5))));

        assertThat(r.getResponse().getStatus()).isEqualTo(409);
        assertThat(r.getResponse().getContentAsString()).contains("asset-not-active");
    }

    @Test
    void duplicateInputIs400() throws Exception {
        String id = created("SUP-T6");

        MvcResult r = transform("SUP-T6", transformBody(UUID.randomUUID(), List.of(id, id),
                List.of(output("yarn", 5))));

        assertThat(r.getResponse().getStatus()).isEqualTo(400);
        assertThat(status(id)).isEqualTo("ACTIVE");
    }

    @Test
    void outputWithSixteenIntegerDigitsIs400() throws Exception {
        String id = created("SUP-T7");

        MvcResult r = transform("SUP-T7", transformBody(UUID.randomUUID(), List.of(id),
                List.of(output("yarn", new java.math.BigDecimal("1234567890123456")))));

        assertThat(r.getResponse().getStatus()).isEqualTo(400);
        assertThat(status(id)).isEqualTo("ACTIVE");
    }

    @Test
    void sixDistinctOutputMaterialsIs400() throws Exception {
        String id = created("SUP-T7");
        List<Map<String, Object>> outs = List.of("AAA", "BBB", "CCC", "DDD", "EEE", "FFF").stream()
                .map(m -> output(m, 1)).toList();

        MvcResult r = transform("SUP-T7", transformBody(UUID.randomUUID(), List.of(id), outs));

        assertThat(r.getResponse().getStatus()).isEqualTo(400);
        assertThat(status(id)).isEqualTo("ACTIVE");
    }

    @Test
    void replayReturnsSameOutputIdsInOrder() throws Exception {
        String a = created("SUP-T8");
        String b = created("SUP-T8");
        var req = transformBody(UUID.randomUUID(), List.of(a, b),
                List.of(output("yarn", 3), output("cotton", 2), output("fabric", 1)));

        MvcResult first = transform("SUP-T8", req);
        MvcResult again = transform("SUP-T8", req);
        MvcResult reordered = transform("SUP-T8", Map.of("requestId", req.get("requestId"), "siteId", req.get("siteId"),
                "inputs", List.of(b, a), "outputs", req.get("outputs")));

        assertThat(first.getResponse().getStatus()).isEqualTo(201);
        assertThat(again.getResponse().getStatus()).isEqualTo(200);
        assertThat(reordered.getResponse().getStatus()).isEqualTo(200);
        assertThat(outputIds(body(json, again))).containsExactlyElementsOf(outputIds(body(json, first)));
        assertThat(body(json, again).get("eventId")).isEqualTo(body(json, first).get("eventId"));
    }

    private static List<String> outputIds(JsonNode res) {
        List<String> ids = new ArrayList<>();
        res.get("assets").forEach(n -> {
            if (n.get("role").asString().equals("OUTPUT")) {
                ids.add(n.get("id").asString());
            }
        });
        return ids;
    }
}
