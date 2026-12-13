package com.ethicalsource.supplier.eligibility;

import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.RequestPostProcessor;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;
import tools.jackson.databind.ObjectMapper;

@SpringBootTest(properties = {
        "esp.security.issuer=http://localhost:8180/realms/esp",
        "esp.security.jwk-set-uri=http://localhost:1/certs",
        "ESP_OTEL_ENABLED=false"})
@AutoConfigureMockMvc
@Testcontainers
class EligibilityApiIT {

    @Container
    @ServiceConnection
    static PostgreSQLContainer postgres = new PostgreSQLContainer("postgres:18-alpine");

    @Autowired MockMvc mvc;
    @Autowired ObjectMapper json;

    private static RequestPostProcessor token(String role, String supplierId) {
        return jwt().jwt(j -> {
            j.subject("user-1").claim("realm_access", Map.of("roles", List.of(role)));
            if (supplierId != null) {
                j.claim("supplier_id", supplierId);
            }
        });
    }

    private static final RequestPostProcessor OFFICER = token("officer", null);
    private static final RequestPostProcessor SERVICE = token("service", null);

    private String approvedSupplierWithVerifiedCotton() throws Exception {
        var body = mvc.perform(post("/api/suppliers").with(OFFICER).contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"name":"Elig Ltd","country":"IN","contactEmail":"a@acme.example"}"""))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString();
        var id = json.readTree(body).get("id").asString();
        mvc.perform(post("/api/suppliers/{id}/approve", id).with(OFFICER)).andExpect(status().isOk());
        var cert = mvc.perform(post("/api/suppliers/{id}/certificates", id).with(OFFICER)
                        .contentType(MediaType.APPLICATION_JSON).content("""
                                {"standard":"GOTS","certificateNumber":"%s","issuer":"CU",
                                 "materials":["cotton"],"validFrom":"2026-01-01","validTo":"2030-01-01"}"""
                                .formatted(UUID.randomUUID())))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString();
        mvc.perform(post("/api/suppliers/{id}/certificates/{c}/verify", id, json.readTree(cert).get("id").asString())
                .with(OFFICER)).andExpect(status().isOk());
        return id;
    }

    @Test
    void serviceTokenGetsTheAgreedShape() throws Exception {
        var id = approvedSupplierWithVerifiedCotton();

        mvc.perform(get("/api/suppliers/{id}/eligibility", id).param("material", "cotton").with(SERVICE))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.supplierId").value(id))
                .andExpect(jsonPath("$.material").value("COTTON"))
                .andExpect(jsonPath("$.eligible").value(true))
                .andExpect(jsonPath("$.status").value("APPROVED"))
                .andExpect(jsonPath("$.reasons").isEmpty())
                .andExpect(jsonPath("$.certificates[0].id").isNotEmpty())
                .andExpect(jsonPath("$.certificates[0].standard").value("GOTS"))
                .andExpect(jsonPath("$.certificates[0].validTo").value("2030-01-01"))
                .andExpect(jsonPath("$.checkedAt").isNotEmpty());
    }

    @Test
    void otherMaterialIsIneligible() throws Exception {
        var id = approvedSupplierWithVerifiedCotton();

        mvc.perform(get("/api/suppliers/{id}/eligibility", id).param("material", "WOOL").with(OFFICER))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.eligible").value(false))
                .andExpect(jsonPath("$.reasons[0]").value("NO_VALID_CERTIFICATE_FOR_MATERIAL"));
    }

    @Test
    void supplierTokenIsForbidden() throws Exception {
        var id = approvedSupplierWithVerifiedCotton();

        mvc.perform(get("/api/suppliers/{id}/eligibility", id).param("material", "COTTON")
                        .with(token("supplier", id)))
                .andExpect(status().isForbidden());
    }

    @Test
    void unknownSupplierIs404() throws Exception {
        mvc.perform(get("/api/suppliers/SUP-999/eligibility").param("material", "COTTON").with(SERVICE))
                .andExpect(status().isNotFound());
    }

    @Test
    void missingBlankOrMalformedMaterialIs400ProblemJson() throws Exception {
        var id = approvedSupplierWithVerifiedCotton();

        mvc.perform(get("/api/suppliers/{id}/eligibility", id).with(SERVICE))
                .andExpect(status().isBadRequest())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON));
        mvc.perform(get("/api/suppliers/{id}/eligibility", id).param("material", "").with(SERVICE))
                .andExpect(status().isBadRequest())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON));
        mvc.perform(get("/api/suppliers/{id}/eligibility", id).param("material", "co-tton").with(SERVICE))
                .andExpect(status().isBadRequest());
    }

    @Test
    void siteParameter() throws Exception {
        var id = approvedSupplierWithVerifiedCotton();
        var body = mvc.perform(post("/api/suppliers/{id}/sites", id).with(OFFICER)
                        .contentType(MediaType.APPLICATION_JSON).content("""
                                {"name":"Mill","kind":"FARM","latitude":12.5,"longitude":77.5}"""))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString();
        var siteId = json.readTree(body).get("id").asString();

        mvc.perform(get("/api/suppliers/{id}/eligibility", id).param("material", "COTTON").param("site", siteId)
                        .with(SERVICE))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.eligible").value(true));
        mvc.perform(get("/api/suppliers/{id}/eligibility", id).param("material", "COTTON")
                        .param("site", UUID.randomUUID().toString()).with(SERVICE))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.eligible").value(false))
                .andExpect(jsonPath("$.reasons[0]").value("SITE_NOT_OWNED"));
        mvc.perform(get("/api/suppliers/{id}/eligibility", id).param("material", "COTTON").param("site", "abc")
                        .with(SERVICE))
                .andExpect(status().isBadRequest())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON));
    }
}
