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
}
