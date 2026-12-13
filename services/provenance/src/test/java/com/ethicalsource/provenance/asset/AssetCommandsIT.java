package com.ethicalsource.provenance.asset;

import static com.ethicalsource.provenance.asset.AssetFlows.body;
import static com.ethicalsource.provenance.asset.AssetFlows.createBody;
import static com.ethicalsource.provenance.asset.AssetFlows.post;
import static org.assertj.core.api.Assertions.assertThat;

import com.ethicalsource.provenance.ProvenanceIT;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.web.servlet.MvcResult;
import tools.jackson.databind.JsonNode;

class AssetCommandsIT extends ProvenanceIT {

    @BeforeEach
    void stubSuppliers() {
        stubEligible("SUP-001");
        stubEligible("SUP-002");
        stubEligible("SUP-003");
    }

    @Autowired JdbcClient jdbc;

    private MvcResult create(String sup, Map<String, ?> b) throws Exception {
        return post(mvc, json, supplier(sup), "/api/provenance/assets", b);
    }

    private JsonNode created(String sup) throws Exception {
        MvcResult r = create(sup, createBody(UUID.randomUUID(), 12.5));
        assertThat(r.getResponse().getStatus()).isEqualTo(201);
        return body(json, r);
    }

    private MvcResult ship(String sup, String assetId, String to) throws Exception {
        return post(mvc, json, supplier(sup), "/api/provenance/assets/" + assetId + "/shipments",
                Map.of("requestId", UUID.randomUUID().toString(), "to", to, "siteId", UUID.randomUUID().toString()));
    }

    private MvcResult receive(String sup, String assetId) throws Exception {
        return post(mvc, json, supplier(sup), "/api/provenance/assets/" + assetId + "/receipt",
                Map.of("requestId", UUID.randomUUID().toString(), "siteId", UUID.randomUUID().toString()));
    }

    private List<String> prevHashes(String eventId) {
        return List.of(jdbc.sql("SELECT prev_hashes FROM ledger_event WHERE id = :id")
                .param("id", UUID.fromString(eventId))
                .query((rs, i) -> (String[]) rs.getArray("prev_hashes").getArray()).single());
    }

    @Test
    void oversizedQuantityIs400BeforeAnySupplierCall() throws Exception {
        MvcResult r = create("SUP-001", createBody(UUID.randomUUID(), new java.math.BigDecimal("1E+16")));

        assertThat(r.getResponse().getStatus()).isEqualTo(400);
        assertThat(r.getResponse().getContentAsString()).contains("validation-failed");
        WIREMOCK.verify(0, com.github.tomakehurst.wiremock.client.WireMock
                .getRequestedFor(com.github.tomakehurst.wiremock.client.WireMock.urlPathMatching("/api/suppliers/.*")));
    }

    @Test
    void createStoresActiveAssetWithEmptyPrevHashes() throws Exception {
        JsonNode c = created("SUP-001");

        assertThat(c.get("type").asString()).isEqualTo("CREATE");
        assertThat(c.get("replayed").asBoolean()).isFalse();
        JsonNode asset = c.get("assets").get(0);
        assertThat(asset.get("status").asString()).isEqualTo("ACTIVE");
        assertThat(asset.get("holderSupplierId").asString()).isEqualTo("SUP-001");
        assertThat(asset.get("material").asString()).isEqualTo("COTTON");
        assertThat(prevHashes(c.get("eventId").asString())).isEmpty();
    }

    @Test
    void shipThenReceiveChainsHashesAndMovesHolder() throws Exception {
        JsonNode c = created("SUP-001");
        String id = c.get("assets").get(0).get("id").asString();

        MvcResult shipped = ship("SUP-001", id, "SUP-002");
        assertThat(shipped.getResponse().getStatus()).isEqualTo(200);
        JsonNode s = body(json, shipped);
        assertThat(s.get("assets").get(0).get("status").asString()).isEqualTo("IN_TRANSIT");
        assertThat(s.get("assets").get(0).get("consignedTo").asString()).isEqualTo("SUP-002");

        MvcResult wrong = receive("SUP-003", id);
        assertThat(wrong.getResponse().getStatus()).isEqualTo(409);
        assertThat(wrong.getResponse().getContentAsString()).contains("not-consignee");

        MvcResult received = receive("SUP-002", id);
        assertThat(received.getResponse().getStatus()).isEqualTo(200);
        JsonNode r = body(json, received);
        assertThat(r.get("assets").get(0).get("status").asString()).isEqualTo("ACTIVE");
        assertThat(r.get("assets").get(0).get("holderSupplierId").asString()).isEqualTo("SUP-002");
        assertThat(prevHashes(r.get("eventId").asString())).containsExactly(s.get("hash").asString());
    }

    @Test
    void cancelAfterReceiveIsConflict() throws Exception {
        String id = created("SUP-001").get("assets").get(0).get("id").asString();
        ship("SUP-001", id, "SUP-002");
        receive("SUP-002", id);

        MvcResult r = post(mvc, json, supplier("SUP-001"), "/api/provenance/assets/" + id + "/shipments/cancel",
                Map.of("requestId", UUID.randomUUID().toString(), "reason", "changed my mind"));
        assertThat(r.getResponse().getStatus()).isEqualTo(409);
    }

    @Test
    void cancelReturnsShipmentToActive() throws Exception {
        String id = created("SUP-001").get("assets").get(0).get("id").asString();
        ship("SUP-001", id, "SUP-002");

        MvcResult r = post(mvc, json, supplier("SUP-001"), "/api/provenance/assets/" + id + "/shipments/cancel",
                Map.of("requestId", UUID.randomUUID().toString(), "reason", "wrong recipient"));
        assertThat(r.getResponse().getStatus()).isEqualTo(200);
        assertThat(body(json, r).get("assets").get(0).get("status").asString()).isEqualTo("ACTIVE");
    }

    @Test
    void officerCannotCreate() throws Exception {
        MvcResult r = post(mvc, json, officer(), "/api/provenance/assets", createBody(UUID.randomUUID(), 1));
        assertThat(r.getResponse().getStatus()).isEqualTo(403);
    }

    @Test
    void unknownAssetIs404() throws Exception {
        MvcResult r = ship("SUP-001", UUID.randomUUID().toString(), "SUP-002");
        assertThat(r.getResponse().getStatus()).isEqualTo(404);
    }

    @Test
    void zeroQuantityIs400() throws Exception {
        assertThat(create("SUP-001", createBody(UUID.randomUUID(), 0)).getResponse().getStatus()).isEqualTo(400);
    }

    @Test
    void unknownUnitIs400() throws Exception {
        var b = new java.util.HashMap<>(createBody(UUID.randomUUID(), 1));
        b.put("unit", "lbs");
        assertThat(create("SUP-001", b).getResponse().getStatus()).isEqualTo(400);
    }

    @Test
    void materialIsNormalised() throws Exception {
        String id = created("SUP-001").get("assets").get(0).get("id").asString();
        assertThat(jdbc.sql("SELECT material FROM asset WHERE id = :id").param("id", UUID.fromString(id))
                .query(String.class).single()).isEqualTo("COTTON");
    }
}
