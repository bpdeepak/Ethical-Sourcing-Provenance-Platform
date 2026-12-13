package com.ethicalsource.provenance.asset;

import static com.ethicalsource.provenance.asset.AssetFlows.create;
import static com.ethicalsource.provenance.asset.AssetFlows.receive;
import static com.ethicalsource.provenance.asset.AssetFlows.ship;
import static com.ethicalsource.provenance.asset.AssetFlows.transform;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.ethicalsource.provenance.ProvenanceIT;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.RequestPostProcessor;

class VisibilityIT extends ProvenanceIT {

    @Autowired JdbcClient jdbc;

    private String cotton;
    private String yarn;

    @BeforeEach
    void build() throws Exception {
        for (String s : List.of("SUP-V1", "SUP-V2", "SUP-V3", "SUP-V4")) {
            stubEligible(s);
        }
        cotton = create(mvc, json, supplier("SUP-V1"), "cotton");
        ship(mvc, json, supplier("SUP-V1"), cotton, "SUP-V2");
        receive(mvc, json, supplier("SUP-V2"), cotton);
        yarn = transform(mvc, json, supplier("SUP-V2"), List.of(cotton), "YARN").getFirst();
    }

    private ResultActions read(RequestPostProcessor who, String path) throws Exception {
        return mvc.perform(get("/api/provenance/assets/" + path).with(who));
    }

    @Test
    void uninvolvedSupplierGets404EverywhereOnTheCotton() throws Exception {
        read(supplier("SUP-V3"), cotton).andExpect(status().isNotFound());
        read(supplier("SUP-V3"), cotton + "/trace?direction=back").andExpect(status().isNotFound());
        read(supplier("SUP-V3"), cotton + "/verify").andExpect(status().isNotFound());
    }

    @Test
    void involvedSupplierSeesCottonAndYarn() throws Exception {
        read(supplier("SUP-V2"), cotton).andExpect(status().isOk());
        read(supplier("SUP-V2"), yarn).andExpect(status().isOk());
        read(supplier("SUP-V2"), yarn + "/trace?direction=back").andExpect(status().isOk());
        read(supplier("SUP-V2"), yarn + "/verify").andExpect(status().isOk());
    }

    @Test
    void forwardTraceIsOfficerOnly() throws Exception {
        read(supplier("SUP-V2"), cotton + "/trace?direction=forward").andExpect(status().isForbidden());
        read(officer(), cotton + "/trace?direction=forward").andExpect(status().isOk());
    }

    @Test
    void consigneeSeesAssetBeforeReceiving() throws Exception {
        String other = create(mvc, json, supplier("SUP-V1"), "cotton");
        ship(mvc, json, supplier("SUP-V1"), other, "SUP-V4");

        read(supplier("SUP-V4"), other).andExpect(status().isOk());
    }

    @Test
    void auditorIsRefusedAndOfficerSeesAll() throws Exception {
        read(auditor(), cotton).andExpect(status().isForbidden());
        read(auditor(), cotton + "/verify").andExpect(status().isForbidden());
        read(officer(), cotton).andExpect(status().isOk());
        read(officer(), java.util.UUID.randomUUID().toString()).andExpect(status().isNotFound());
    }

    @Test
    void formerHoldersSeeOnlyHistoryUpToTheirOwnLastEvent() throws Exception {
        String bale = create(mvc, json, supplier("SUP-V1"), "cotton");
        ship(mvc, json, supplier("SUP-V1"), bale, "SUP-V2");
        receive(mvc, json, supplier("SUP-V2"), bale);
        ship(mvc, json, supplier("SUP-V2"), bale, "SUP-V3");
        receive(mvc, json, supplier("SUP-V3"), bale);

        var first = detail(supplier("SUP-V1"), bale);
        var former = detail(supplier("SUP-V2"), bale);
        var holder = detail(supplier("SUP-V3"), bale);
        var officerView = detail(officer(), bale);

        org.assertj.core.api.Assertions.assertThat(first.get("events")).hasSize(2);
        org.assertj.core.api.Assertions.assertThat(first.get("asset").get("holderSupplierId").isNull()).isTrue();
        org.assertj.core.api.Assertions.assertThat(first.get("asset").get("consignedTo").isNull()).isTrue();
        org.assertj.core.api.Assertions.assertThat(first.get("asset").get("siteId").isNull()).isTrue();
        org.assertj.core.api.Assertions.assertThat(first.get("asset").get("headHash").isNull()).isTrue();
        org.assertj.core.api.Assertions.assertThat(former.get("asset").get("siteId").isNull()).isTrue();
        org.assertj.core.api.Assertions.assertThat(former.get("asset").get("headHash").isNull()).isTrue();
        org.assertj.core.api.Assertions.assertThat(holder.get("asset").get("headHash").isNull()).isFalse();
        org.assertj.core.api.Assertions.assertThat(former.get("events")).hasSize(4);
        org.assertj.core.api.Assertions.assertThat(former.get("asset").get("holderSupplierId").isNull()).isTrue();
        org.assertj.core.api.Assertions.assertThat(holder.get("events")).hasSize(5);
        org.assertj.core.api.Assertions.assertThat(holder.get("asset").get("holderSupplierId").asString())
                .isEqualTo("SUP-V3");
        org.assertj.core.api.Assertions.assertThat(officerView.get("events")).hasSize(5);
    }

    private tools.jackson.databind.JsonNode detail(RequestPostProcessor who, String id) throws Exception {
        return json.readTree(read(who, id).andExpect(status().isOk()).andReturn().getResponse()
                .getContentAsString());
    }

    @Test
    void traceRootHidesTheCurrentHolderFromFormerHolders() throws Exception {
        String bale = create(mvc, json, supplier("SUP-V1"), "cotton");
        ship(mvc, json, supplier("SUP-V1"), bale, "SUP-V2");
        receive(mvc, json, supplier("SUP-V2"), bale);

        String path = bale + "/trace?direction=back";
        var former = trace(supplier("SUP-V1"), path);
        var holder = trace(supplier("SUP-V2"), path);
        var officerView = trace(officer(), path);

        org.assertj.core.api.Assertions.assertThat(former.get("nodes").get(0).get("holderSupplierId").isNull())
                .isTrue();
        org.assertj.core.api.Assertions.assertThat(former.get("nodes").get(0).get("status").asString())
                .isEqualTo("ACTIVE");
        org.assertj.core.api.Assertions.assertThat(holder.get("nodes").get(0).get("holderSupplierId").asString())
                .isEqualTo("SUP-V2");
        org.assertj.core.api.Assertions.assertThat(officerView.get("nodes").get(0).get("holderSupplierId")
                .asString()).isEqualTo("SUP-V2");
    }

    @Test
    void formerHolderTraceRootKeepsOriginButHidesHolder() throws Exception {
        String bale = create(mvc, json, supplier("SUP-V1"), "cotton");
        ship(mvc, json, supplier("SUP-V1"), bale, "SUP-V2");
        receive(mvc, json, supplier("SUP-V2"), bale);

        var nodes = trace(supplier("SUP-V1"), bale + "/trace?direction=back").get("nodes");
        assertThat(nodes).hasSize(1);
        var root = nodes.get(0);

        assertThat(root.get("holderSupplierId").isNull()).isTrue();
        assertThat(root.get("originType").asString()).isEqualTo("CREATE");
        assertThat(root.get("originActorSupplierId").asString()).isEqualTo("SUP-V1");
        assertThat(root.get("originSiteId").isNull()).isFalse();
        assertThat(root.get("originAt").isNull()).isFalse();
    }

    private tools.jackson.databind.JsonNode trace(RequestPostProcessor who, String path) throws Exception {
        return detail(who, path);
    }

    private long ledgerRows() {
        return jdbc.sql("SELECT count(*) FROM ledger_event").query(Long.class).single();
    }

    private ResultActions write(RequestPostProcessor who, String path, java.util.Map<String, ?> body)
            throws Exception {
        return mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post(path).with(who)
                .contentType(org.springframework.http.MediaType.APPLICATION_JSON)
                .content(json.writeValueAsString(body)));
    }

    private static String id() {
        return java.util.UUID.randomUUID().toString();
    }

    private static final String NOT_FOUND = "https://errors.ethicalsource.dev/not-found";

    @Test
    void shipOnAssetNeverSeenIs404() throws Exception {
        long before = ledgerRows();
        write(supplier("SUP-V3"), "/api/provenance/assets/" + cotton + "/shipments",
                java.util.Map.of("requestId", id(), "to", "SUP-V4", "siteId", id()))
                .andExpect(status().isNotFound())
                .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath("$.type")
                        .value(NOT_FOUND));
        assertThat(ledgerRows()).isEqualTo(before);
    }

    @Test
    void receiveAndCancelOnUnseenAssetAre404() throws Exception {
        long before = ledgerRows();
        write(supplier("SUP-V3"), "/api/provenance/assets/" + cotton + "/receipt",
                java.util.Map.of("requestId", id(), "siteId", id()))
                .andExpect(status().isNotFound())
                .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath("$.type")
                        .value(NOT_FOUND));
        write(supplier("SUP-V3"), "/api/provenance/assets/" + cotton + "/shipments/cancel",
                java.util.Map.of("requestId", id(), "reason", "nope"))
                .andExpect(status().isNotFound())
                .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath("$.type")
                        .value(NOT_FOUND));
        assertThat(ledgerRows()).isEqualTo(before);
    }

    @Test
    void formerHolderMayStillGet409OnAssetItSees() throws Exception {
        String bale = create(mvc, json, supplier("SUP-V1"), "cotton");
        ship(mvc, json, supplier("SUP-V1"), bale, "SUP-V2");
        receive(mvc, json, supplier("SUP-V2"), bale);
        write(supplier("SUP-V1"), "/api/provenance/assets/" + bale + "/shipments",
                java.util.Map.of("requestId", id(), "to", "SUP-V3", "siteId", id()))
                .andExpect(status().isConflict())
                .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath("$.type")
                        .value("https://errors.ethicalsource.dev/not-holder"));
    }

    @Test
    void verifyHidesEventCountFromFormerHolder() throws Exception {
        var former = detail(supplier("SUP-V1"), cotton + "/verify");
        assertThat(former.get("valid").asBoolean()).isTrue();
        assertThat(former.get("eventsChecked").isNull()).isTrue();
        assertThat(detail(officer(), cotton + "/verify").get("eventsChecked").asInt()).isPositive();
        assertThat(detail(supplier("SUP-V2"), yarn + "/verify").get("eventsChecked").asInt()).isPositive();
    }

    @Test
    void verifyHidesBreaksAfterAFormerHoldersCustody() throws Exception {
        String receive = eventOf(cotton, "RECEIVE");
        breakHash(receive);

        var former = detail(supplier("SUP-V1"), cotton + "/verify");
        assertThat(former.get("valid").asBoolean()).isTrue();
        assertThat(former.get("firstBroken").isNull()).isTrue();
        var officer = detail(officer(), cotton + "/verify");
        assertThat(officer.get("valid").asBoolean()).isFalse();
        assertThat(officer.get("firstBroken").get("eventId").asText()).isEqualTo(receive);
    }

    @Test
    void verifyShowsAFormerHolderBreaksInItsOwnHistory() throws Exception {
        String create = eventOf(cotton, "CREATE");
        breakHash(create);

        var former = detail(supplier("SUP-V1"), cotton + "/verify");
        assertThat(former.get("valid").asBoolean()).isFalse();
        assertThat(former.get("firstBroken").get("eventId").asText()).isEqualTo(create);
    }

    private String eventOf(String asset, String type) {
        return jdbc.sql("""
                SELECT e.id FROM ledger_event e JOIN ledger_event_asset ea ON ea.event_id = e.id
                WHERE ea.asset_id = CAST(:a AS uuid) AND e.type = :t""")
                .param("a", asset).param("t", type).query(String.class).single();
    }

    private void breakHash(String eventId) {
        jdbc.sql("ALTER TABLE ledger_event DISABLE TRIGGER USER").update();
        try {
            jdbc.sql("UPDATE ledger_event SET occurred_at = occurred_at + interval '1 second' WHERE id = CAST(:id AS uuid)")
                    .param("id", eventId).update();
        } finally {
            jdbc.sql("ALTER TABLE ledger_event ENABLE TRIGGER USER").update();
        }
    }
}
