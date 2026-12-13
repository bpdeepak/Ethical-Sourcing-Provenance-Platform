package com.ethicalsource.provenance.asset;

import org.springframework.test.web.servlet.request.MockMvcRequestBuilders;

import java.util.Map;
import java.util.UUID;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.RequestPostProcessor;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

/** Request helpers shared by the asset command ITs. */
public final class AssetFlows {

    private AssetFlows() {}

    public static MvcResult post(MockMvc mvc, ObjectMapper json, RequestPostProcessor who, String path, Map<String, ?> body)
            throws Exception {
        return mvc.perform(MockMvcRequestBuilders.post(path).with(who).contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsString(body))).andReturn();
    }

    public static Map<String, Object> createBody(UUID requestId, Object quantity) {
        return Map.of("requestId", requestId.toString(), "material", "cotton", "quantity", quantity, "unit", "kg",
                "siteId", UUID.randomUUID().toString());
    }

    public static JsonNode body(ObjectMapper json, MvcResult r) throws Exception {
        return json.readTree(r.getResponse().getContentAsString());
    }

    public static String create(MockMvc mvc, ObjectMapper json, RequestPostProcessor who, String material)
            throws Exception {
        var b = Map.of("requestId", UUID.randomUUID().toString(), "material", material, "quantity", 10, "unit", "kg",
                "siteId", UUID.randomUUID().toString());
        return body(json, post(mvc, json, who, "/api/provenance/assets", b)).get("assets").get(0).get("id").asString();
    }

    public static void ship(MockMvc mvc, ObjectMapper json, RequestPostProcessor who, String id, String to)
            throws Exception {
        post(mvc, json, who, "/api/provenance/assets/" + id + "/shipments", Map.of("requestId",
                UUID.randomUUID().toString(), "to", to, "siteId", UUID.randomUUID().toString()));
    }

    public static void receive(MockMvc mvc, ObjectMapper json, RequestPostProcessor who, String id) throws Exception {
        post(mvc, json, who, "/api/provenance/assets/" + id + "/receipt", Map.of("requestId",
                UUID.randomUUID().toString(), "siteId", UUID.randomUUID().toString()));
    }

    /** Transforms the inputs into one output per material; returns the output asset ids in order. */
    public static java.util.List<String> transform(MockMvc mvc, ObjectMapper json, RequestPostProcessor who,
            java.util.List<String> inputs, String... outputMaterials) throws Exception {
        var outs = java.util.Arrays.stream(outputMaterials)
                .map(m -> Map.of("material", m, "quantity", 1, "unit", "kg")).toList();
        var r = post(mvc, json, who, "/api/provenance/transformations", Map.of("requestId",
                UUID.randomUUID().toString(), "siteId", UUID.randomUUID().toString(), "inputs", inputs,
                "outputs", outs));
        var ids = new java.util.ArrayList<String>();
        body(json, r).get("assets").forEach(a -> {
            if ("OUTPUT".equals(a.get("role").asString())) {
                ids.add(a.get("id").asString());
            }
        });
        return ids;
    }
}
