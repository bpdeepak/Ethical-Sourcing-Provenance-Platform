package com.ethicalsource.supplier.me;

import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.ethicalsource.platform.security.PlatformSecurityAutoConfiguration;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

@WebMvcTest(MeController.class)
@Import(PlatformSecurityAutoConfiguration.class)
@TestPropertySource(properties = {
        "esp.security.issuer=http://localhost:8180/realms/esp",
        "esp.security.jwk-set-uri=http://localhost:1/certs"})
class MeControllerTest {

    @Autowired MockMvc mvc;
    @MockitoBean JwtDecoder unusedDecoder;

    private static org.springframework.test.web.servlet.request.RequestPostProcessor token(
            String role, String supplierId) {
        return jwt().jwt(j -> {
            j.subject("user-1").claim("realm_access", Map.of("roles", List.of(role)));
            if (supplierId != null) {
                j.claim("supplier_id", supplierId);
            }
        });
    }

    @Test
    void supplierSeesOwnSupplierId() throws Exception {
        mvc.perform(get("/api/suppliers/me").with(token("supplier", "SUP-001")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.userId").value("user-1"))
                .andExpect(jsonPath("$.supplierId").value("SUP-001"))
                .andExpect(jsonPath("$.roles[0]").value("SUPPLIER"));
    }

    @Test
    void officerHasNullSupplierId() throws Exception {
        mvc.perform(get("/api/suppliers/me").with(token("officer", null)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.supplierId").doesNotExist())
                .andExpect(jsonPath("$.roles[0]").value("OFFICER"));
    }

    @Test
    void anonymousIs401() throws Exception {
        mvc.perform(get("/api/suppliers/me")).andExpect(status().isUnauthorized());
    }
}
