package com.ethicalsource.provenance.asset;

import static com.ethicalsource.provenance.asset.AssetFlows.body;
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
import tools.jackson.databind.JsonNode;

class AssetQueriesIT extends ProvenanceIT {

    @BeforeEach
    void stub() {
        stubEligible("SUP-Q1");
        stubEligible("SUP-Q2");
    }

    private JsonNode list(org.springframework.test.web.servlet.request.RequestPostProcessor who, String query)
            throws Exception {
        return body(json, mvc.perform(get("/api/provenance/assets" + query).with(who)).andReturn());
    }

    @Test
    void supplierListIgnoresForeignHolderFilter() throws Exception {
        create(mvc, json, supplier("SUP-Q1"), "cotton");
        create(mvc, json, supplier("SUP-Q2"), "cotton");

        JsonNode page = list(supplier("SUP-Q2"), "?holder=SUP-Q1&size=100");

        assertThat(page.get("content")).isNotEmpty();
        page.get("content").forEach(a -> assertThat(
                "SUP-Q2".equals(a.get("holderSupplierId").asString()) || "SUP-Q2".equals(a.get("consignedTo").asString()))
                .isTrue());
    }

    @Test
    void supplierListIncludesIncomingShipmentsUntilReceivedThenFollowsCustody() throws Exception {
        stubEligible("SUP-Q3");
        stubEligible("SUP-Q4");
        stubEligible("SUP-Q5");
        String id = create(mvc, json, supplier("SUP-Q3"), "cotton");
        ship(mvc, json, supplier("SUP-Q3"), id, "SUP-Q4");

        assertThat(list(supplier("SUP-Q4"), "?size=100").get("content"))
                .anyMatch(a -> a.get("id").asString().equals(id) && a.get("status").asString().equals("IN_TRANSIT"));
        assertThat(list(supplier("SUP-Q5"), "?size=100").get("content"))
                .noneMatch(a -> a.get("id").asString().equals(id));

        receive(mvc, json, supplier("SUP-Q4"), id);

        assertThat(list(supplier("SUP-Q4"), "?size=100").get("content"))
                .anyMatch(a -> a.get("id").asString().equals(id));
        assertThat(list(supplier("SUP-Q3"), "?size=100").get("content"))
                .noneMatch(a -> a.get("id").asString().equals(id));
    }

    @Test
    void officerFiltersByHolderAndStatus() throws Exception {
        String id = create(mvc, json, supplier("SUP-Q1"), "cotton");
        ship(mvc, json, supplier("SUP-Q1"), id, "SUP-Q2");

        JsonNode page = list(officer(), "?holder=SUP-Q1&status=IN_TRANSIT&material=cotton&size=100");

        assertThat(page.get("content")).anyMatch(a -> a.get("id").asString().equals(id));
        page.get("content").forEach(a -> assertThat(a.get("status").asString()).isEqualTo("IN_TRANSIT"));
    }

    @Test
    void listsWhatASupplierMadeAfterItWasSold() throws Exception {
        stubEligible("SUP-Q6");
        stubEligible("SUP-Q7");
        String harvest = create(mvc, json, supplier("SUP-Q6"), "cotton");
        String input = create(mvc, json, supplier("SUP-Q6"), "cotton");
        String output = transform(mvc, json, supplier("SUP-Q6"), List.of(input), "yarn").get(0);
        ship(mvc, json, supplier("SUP-Q6"), output, "SUP-Q7");
        receive(mvc, json, supplier("SUP-Q7"), output);

        assertThat(ids(list(officer(), "?madeBy=SUP-Q6&size=100"))).containsExactlyInAnyOrder(harvest, input, output);
        assertThat(ids(list(officer(), "?madeBy=SUP-Q7&size=100"))).isEmpty();
        assertThat(ids(list(officer(), "?madeBy=SUP-Q6&status=CONSUMED&size=100"))).containsExactly(input);
        // Own id: the filter would return nothing here if it applied to a supplier.
        assertThat(ids(list(supplier("SUP-Q7"), "?madeBy=SUP-Q7&size=100"))).containsExactly(output);

        String cloth = transform(mvc, json, supplier("SUP-Q7"), List.of(output), "fabric").get(0);

        assertThat(ids(list(officer(), "?madeBy=SUP-Q7&size=100"))).containsExactly(cloth);
    }

    private static List<String> ids(JsonNode page) {
        return page.get("content").values().stream().map(a -> a.get("id").asString()).toList();
    }

    @Test
    void detailShowsEventsNewestFirst() throws Exception {
        String id = create(mvc, json, supplier("SUP-Q1"), "cotton");
        ship(mvc, json, supplier("SUP-Q1"), id, "SUP-Q2");

        JsonNode detail = body(json, mvc.perform(get("/api/provenance/assets/" + id).with(supplier("SUP-Q1")))
                .andReturn());

        assertThat(detail.get("events")).hasSize(2);
        assertThat(detail.get("events").get(0).get("type").asString()).isEqualTo("SHIP");
        assertThat(detail.get("events").get(1).get("type").asString()).isEqualTo("CREATE");
    }

    @Test
    void invalidParametersAre400() throws Exception {
        String id = create(mvc, json, supplier("SUP-Q1"), "cotton");
        String trace = "/api/provenance/assets/" + id + "/trace";

        mvc.perform(get(trace + "?maxDepth=0").with(supplier("SUP-Q1"))).andExpect(status().isBadRequest());
        mvc.perform(get(trace + "?maxDepth=201").with(supplier("SUP-Q1"))).andExpect(status().isBadRequest());
        mvc.perform(get(trace + "?direction=sideways").with(supplier("SUP-Q1"))).andExpect(status().isBadRequest());
        mvc.perform(get("/api/provenance/assets?size=101").with(officer())).andExpect(status().isBadRequest());
    }
}
