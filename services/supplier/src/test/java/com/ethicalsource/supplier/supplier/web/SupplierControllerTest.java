package com.ethicalsource.supplier.supplier.web;

import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.ethicalsource.platform.security.PlatformSecurityAutoConfiguration;
import com.ethicalsource.platform.web.ForbiddenException;
import com.ethicalsource.platform.web.PlatformWebAutoConfiguration;
import com.ethicalsource.supplier.supplier.Supplier;
import com.ethicalsource.supplier.supplier.SupplierService;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.RequestPostProcessor;

@WebMvcTest({SupplierController.class, SiteController.class})
@Import({PlatformSecurityAutoConfiguration.class, PlatformWebAutoConfiguration.class})
@TestPropertySource(properties = {
        "esp.security.issuer=http://localhost:8180/realms/esp",
        "esp.security.jwk-set-uri=http://localhost:1/certs"})
class SupplierControllerTest {

    @Autowired MockMvc mvc;
    @MockitoBean JwtDecoder unusedDecoder;
    @MockitoBean SupplierService service;

    private static RequestPostProcessor token(String role) {
        return jwt().jwt(j -> j.subject("user-1").claim("realm_access", Map.of("roles", List.of(role))));
    }

    private static final String VALID = """
            {"name":"Acme Cotton","country":"IN","contactEmail":"a@acme.example"}""";

    @Test
    void officerCreateReturns201WithLocation() throws Exception {
        when(service.register(any(), any(), any(), any())).thenReturn(
                Supplier.register("SUP-001", "Acme Cotton", "IN", "a@acme.example"));

        mvc.perform(post("/api/suppliers").with(token("officer")).contentType(MediaType.APPLICATION_JSON)
                        .content(VALID))
                .andExpect(status().isCreated())
                .andExpect(header().string("Location", "/api/suppliers/SUP-001"))
                .andExpect(jsonPath("$.id").value("SUP-001"))
                .andExpect(jsonPath("$.status").value("PENDING"))
                .andExpect(jsonPath("$.trustScore").value(70));
    }

    @Test
    void lowercaseCountryIsRejectedWithFieldError() throws Exception {
        mvc.perform(post("/api/suppliers").with(token("officer")).contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"name":"Acme Cotton","country":"india","contactEmail":"a@acme.example"}"""))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors[0].field").value("country"));
        verifyNoInteractions(service);
    }

    @Test
    void supplierRoleCannotCreate() throws Exception {
        when(service.register(any(), any(), any(), any()))
                .thenThrow(new ForbiddenException("Insufficient role for this operation"));
        mvc.perform(post("/api/suppliers").with(token("supplier")).contentType(MediaType.APPLICATION_JSON)
                        .content(VALID))
                .andExpect(status().isForbidden())
                .andExpect(header().string("Content-Type", "application/problem+json"));
    }

    @Test
    void pageSizeOver100IsRejected() throws Exception {
        mvc.perform(get("/api/suppliers").param("size", "500").with(token("officer")))
                .andExpect(status().isBadRequest());
        verifyNoInteractions(service);
    }

    @Test
    void emptyReasonIsRejected() throws Exception {
        mvc.perform(post("/api/suppliers/SUP-001/ban").with(token("officer"))
                        .contentType(MediaType.APPLICATION_JSON).content("""
                                {"reason":""}"""))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors[0].field").value("reason"));
    }

    @Test
    void optimisticLockFailureIs409Problem() throws Exception {
        when(service.approve(any(), any())).thenThrow(new OptimisticLockingFailureException("stale"));

        mvc.perform(post("/api/suppliers/SUP-001/approve").with(token("officer")))
                .andExpect(status().isConflict())
                .andExpect(header().string("Content-Type", "application/problem+json"))
                .andExpect(jsonPath("$.type").value("https://errors.ethicalsource.dev/concurrent-modification"))
                .andExpect(jsonPath("$.detail").value("The supplier was changed by someone else; reload and retry"));
    }
}
