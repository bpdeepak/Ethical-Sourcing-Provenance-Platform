package com.ethicalsource.supplier.certificate;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.ethicalsource.supplier.SupplierIT;
import com.ethicalsource.supplier.certificate.events.CertificateExpired;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.test.context.event.ApplicationEvents;
import org.springframework.test.context.event.RecordApplicationEvents;
import org.springframework.test.web.servlet.request.RequestPostProcessor;

@RecordApplicationEvents
class CertificateExpiryJobIT extends SupplierIT {

    @Autowired CertificateExpiryJob job;
    @Autowired ApplicationEvents events;

    private static final RequestPostProcessor OFFICER = jwt().jwt(j -> j.subject("officer-1")
            .claim("realm_access", Map.of("roles", List.of("officer"))));

    private String supplier() throws Exception {
        var body = mvc.perform(post("/api/suppliers").with(OFFICER).contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"name":"Expiry Ltd","country":"IN","contactEmail":"a@acme.example"}"""))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString();
        return json.readTree(body).get("id").asString();
    }

    private String verifiedCertificate(String supplierId, String number, LocalDate validTo) throws Exception {
        var body = mvc.perform(post("/api/suppliers/{id}/certificates", supplierId).with(OFFICER)
                        .contentType(MediaType.APPLICATION_JSON).content("""
                                {"standard":"GOTS","certificateNumber":"%s","issuer":"CU","materials":["COTTON"],
                                 "validFrom":"2020-01-01","validTo":"2099-01-01"}""".formatted(number)))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString();
        var id = json.readTree(body).get("id").asString();
        mvc.perform(post("/api/suppliers/{s}/certificates/{c}/verify", supplierId, id).with(OFFICER))
                .andExpect(status().isOk());
        // Verification forbids past validTo, so the lapse is backdated directly
        jdbc.sql("UPDATE certificate SET valid_to = :d WHERE id = :id::uuid").param("d", validTo).param("id", id)
                .update();
        return id;
    }

    private long expiredEventCount(String supplierId) {
        return events.stream(CertificateExpired.class).filter(e -> e.supplierId().equals(supplierId)).count();
    }

    @Test
    void expiresOnlyLapsedVerifiedCertificatesAndEmitsOneEventEach() throws Exception {
        var today = LocalDate.of(2026, 12, 13);
        var sup = supplier();
        var lapsed = verifiedCertificate(sup, "E-1", today.minusDays(1));
        var current = verifiedCertificate(sup, "E-2", today);

        int count = job.expireDue(today);

        assertThat(count).isEqualTo(1);
        assertThat(statusOf(lapsed)).isEqualTo("EXPIRED");
        assertThat(statusOf(current)).isEqualTo("VERIFIED");
        assertThat(expiredEventCount(sup)).isEqualTo(1);
        assertThat(job.expireDue(today)).isZero();
        assertThat(expiredEventCount(sup)).isEqualTo(1);
    }

    private String statusOf(String id) {
        return jdbc.sql("SELECT status FROM certificate WHERE id = :id::uuid").param("id", id)
                .query(String.class).single();
    }
}
