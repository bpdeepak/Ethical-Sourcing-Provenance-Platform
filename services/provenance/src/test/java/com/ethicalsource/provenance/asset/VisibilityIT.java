package com.ethicalsource.provenance.asset;

import static com.ethicalsource.provenance.asset.AssetFlows.create;
import static com.ethicalsource.provenance.asset.AssetFlows.receive;
import static com.ethicalsource.provenance.asset.AssetFlows.ship;
import static com.ethicalsource.provenance.asset.AssetFlows.transform;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.ethicalsource.provenance.ProvenanceIT;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.RequestPostProcessor;

class VisibilityIT extends ProvenanceIT {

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

    private tools.jackson.databind.JsonNode trace(RequestPostProcessor who, String path) throws Exception {
        return detail(who, path);
    }
}
