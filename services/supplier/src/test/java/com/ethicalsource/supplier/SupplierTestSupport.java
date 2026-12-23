package com.ethicalsource.supplier;

import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.List;
import java.util.Map;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.RequestPostProcessor;
import tools.jackson.databind.ObjectMapper;

/** Role tokens and supplier API helpers, without any container or context setup. */
public abstract class SupplierTestSupport {

    protected static final RequestPostProcessor OFFICER = token("officer", null);
    protected static final RequestPostProcessor AUDITOR = token("auditor", null);

    @Autowired protected MockMvc mvc;
    @Autowired protected JdbcClient jdbc;
    @Autowired protected ObjectMapper json;

    protected static RequestPostProcessor token(String role, String supplierId) {
        return jwt().jwt(j -> {
            j.subject("user-1").claim("realm_access", Map.of("roles", List.of(role)));
            if (supplierId != null) {
                j.claim("supplier_id", supplierId);
            }
        });
    }

    protected String createSupplier(String name) throws Exception {
        var body = mvc.perform(post("/api/suppliers").with(OFFICER).contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"name":"%s","country":"IN","contactEmail":"a@acme.example"}""".formatted(name)))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        return json.readTree(body).get("id").asString();
    }

    protected void approve(String id) throws Exception {
        mvc.perform(post("/api/suppliers/{id}/approve", id).with(OFFICER)).andExpect(status().isOk());
    }
}
