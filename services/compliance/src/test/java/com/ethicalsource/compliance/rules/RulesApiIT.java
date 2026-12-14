package com.ethicalsource.compliance.rules;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.ethicalsource.compliance.ComplianceIT;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;

class RulesApiIT extends ComplianceIT {

    private static final String RULES = "/api/compliance/rules";

    private static final String SECOND_TRUST_RULE = """
            {"type":"TRUST_SCORE_BELOW","name":"Trust score below 40","severity":"CRITICAL","params":{"threshold":40}}""";

    @Test
    void officerListsTheSeededRules() throws Exception {
        mvc.perform(get(RULES).with(officer()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(4))
                .andExpect(jsonPath("$[?(@.type=='TRUST_SCORE_BELOW')].params.threshold").value(50));
        mvc.perform(get(RULES + "/" + YIELD_RULE).with(officer()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.type").value("YIELD_EXCEEDED"))
                .andExpect(jsonPath("$.params.tolerancePercent").value(5))
                .andExpect(jsonPath("$.version").value(0));
    }

    @Test
    void officerCreatesASecondTrustRule() throws Exception {
        mvc.perform(post(RULES).with(officer()).contentType(MediaType.APPLICATION_JSON).content(SECOND_TRUST_RULE))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.type").value("TRUST_SCORE_BELOW"))
                .andExpect(jsonPath("$.params.threshold").value(40))
                .andExpect(jsonPath("$.enabled").value(true));
        mvc.perform(get(RULES).with(officer())).andExpect(jsonPath("$.length()").value(5));
    }

    @Test
    void unknownRuleIsNotFound() throws Exception {
        mvc.perform(get(RULES + "/a1000000-0000-4000-8000-0000000000ff").with(officer()))
                .andExpect(status().isNotFound());
    }

    @Test
    void thresholdOutOfRangeIsRejected() throws Exception {
        mvc.perform(post(RULES).with(officer()).contentType(MediaType.APPLICATION_JSON).content("""
                {"type":"TRUST_SCORE_BELOW","name":"Too high","severity":"LOW","params":{"threshold":101}}"""))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.type").value("https://errors.ethicalsource.dev/validation-failed"));
    }

    @Test
    void missingParamsAreRejected() throws Exception {
        mvc.perform(post(RULES).with(officer()).contentType(MediaType.APPLICATION_JSON).content("""
                {"type":"CERTIFICATE_EXPIRING","name":"No window","severity":"LOW","params":{}}"""))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.type").value("https://errors.ethicalsource.dev/validation-failed"));
    }

    @Test
    void officerUpdatesARuleAndTheVersionAdvances() throws Exception {
        mvc.perform(put(RULES + "/" + TRUST_RULE).with(officer()).contentType(MediaType.APPLICATION_JSON).content("""
                {"name":"Trust below 45","severity":"MEDIUM","params":{"threshold":45},"enabled":false,"version":0}"""))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.name").value("Trust below 45"))
                .andExpect(jsonPath("$.params.threshold").value(45))
                .andExpect(jsonPath("$.enabled").value(false))
                .andExpect(jsonPath("$.version").value(1));
    }

    @Test
    void staleVersionIsAConflict() throws Exception {
        var body = """
                {"name":"Renamed","severity":"LOW","params":{"threshold":50},"enabled":true,"version":%d}""";
        mvc.perform(put(RULES + "/" + TRUST_RULE).with(officer()).contentType(MediaType.APPLICATION_JSON)
                .content(body.formatted(0))).andExpect(status().isOk());

        mvc.perform(put(RULES + "/" + TRUST_RULE).with(officer()).contentType(MediaType.APPLICATION_JSON)
                .content(body.formatted(0)))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.type").value("https://errors.ethicalsource.dev/concurrent-modification"));
    }

    @Test
    void supplierCannotCreateRules() throws Exception {
        mvc.perform(post(RULES).with(supplier("SUP-001")).contentType(MediaType.APPLICATION_JSON)
                .content(SECOND_TRUST_RULE)).andExpect(status().isForbidden());
    }

    @Test
    void auditorAndSupplierCannotReadRules() throws Exception {
        mvc.perform(get(RULES).with(auditor("aud-1"))).andExpect(status().isForbidden());
        mvc.perform(get(RULES + "/" + YIELD_RULE).with(auditor("aud-1"))).andExpect(status().isForbidden());
        mvc.perform(get(RULES).with(supplier("SUP-001"))).andExpect(status().isForbidden());
    }

    @Test
    void ruleTypesListFourWithSchemas() throws Exception {
        mvc.perform(get("/api/compliance/rule-types").with(officer()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(4))
                .andExpect(jsonPath("$[?(@.code=='YIELD_EXCEEDED')].affectsTrust").value(true))
                .andExpect(jsonPath("$[?(@.code=='TRUST_SCORE_BELOW')].paramsSchema.properties.threshold.maximum")
                        .value(100))
                .andExpect(jsonPath("$[0].description").isNotEmpty())
                .andExpect(jsonPath("$[0].trigger").isNotEmpty());
        mvc.perform(get("/api/compliance/rule-types").with(auditor("aud-1"))).andExpect(status().isOk());
        mvc.perform(get("/api/compliance/rule-types").with(supplier("SUP-001"))).andExpect(status().isForbidden());
    }

    @Test
    void yieldsAreReadableByOfficerAndAuditorOnly() throws Exception {
        mvc.perform(get("/api/compliance/yields").with(officer()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(6))
                .andExpect(jsonPath("$[?(@.inputMaterial=='COTTON' && @.outputMaterial=='YARN')].maxYield")
                        .value(0.95));
        mvc.perform(get("/api/compliance/yields").with(auditor("aud-1"))).andExpect(status().isOk());
        mvc.perform(get("/api/compliance/yields").with(supplier("SUP-001"))).andExpect(status().isForbidden());
    }
}
