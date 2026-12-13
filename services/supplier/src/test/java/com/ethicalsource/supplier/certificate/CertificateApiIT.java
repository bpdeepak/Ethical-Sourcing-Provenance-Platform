package com.ethicalsource.supplier.certificate;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.ethicalsource.contracts.ContractSchemas;
import com.ethicalsource.supplier.events.KafkaOutboxITSupport;
import java.time.Duration;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import org.hamcrest.Matchers;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.RequestPostProcessor;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.kafka.KafkaContainer;
import org.testcontainers.postgresql.PostgreSQLContainer;
import tools.jackson.databind.ObjectMapper;

@SpringBootTest(properties = {
        "esp.security.issuer=http://localhost:8180/realms/esp",
        "esp.security.jwk-set-uri=http://localhost:1/certs",
        "namastack.outbox.enabled=true",
        "ESP_OTEL_ENABLED=false"})
@AutoConfigureMockMvc
@Testcontainers
class CertificateApiIT {

    @Container
    @ServiceConnection
    static PostgreSQLContainer postgres = new PostgreSQLContainer("postgres:18-alpine");

    @Container
    @ServiceConnection
    static KafkaContainer kafka = new KafkaContainer(KafkaOutboxITSupport.KAFKA_IMAGE);

    @Autowired MockMvc mvc;
    @Autowired JdbcClient jdbc;
    @Autowired ObjectMapper json;
    @Autowired CertificateExpiryJob expiryJob;

    private static RequestPostProcessor token(String role, String supplierId) {
        return jwt().jwt(j -> {
            j.subject("user-1").claim("realm_access", Map.of("roles", List.of(role)));
            if (supplierId != null) {
                j.claim("supplier_id", supplierId);
            }
        });
    }

    private static final RequestPostProcessor OFFICER = token("officer", null);
    private static final RequestPostProcessor AUDITOR = token("auditor", null);

    private String createSupplier(String name) throws Exception {
        var body = mvc.perform(post("/api/suppliers").with(OFFICER).contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"name":"%s","country":"IN","contactEmail":"a@acme.example"}""".formatted(name)))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        return json.readTree(body).get("id").asString();
    }

    private static String certJson(String number, String from, String to) {
        return """
                {"standard":"GOTS","certificateNumber":"%s","issuer":"Control Union",
                 "materials":["cotton","wool_blend"],"validFrom":"%s","validTo":"%s"}"""
                .formatted(number, from, to);
    }

    private String submit(String supplierId, String number) throws Exception {
        var body = mvc.perform(post("/api/suppliers/{id}/certificates", supplierId).with(token("supplier", supplierId))
                        .contentType(MediaType.APPLICATION_JSON).content(certJson(number, "2026-01-01", "2030-01-01")))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        return json.readTree(body).get("id").asString();
    }

    @Test
    void supplierSubmitsOwnCertificateAndMaterialsAreNormalised() throws Exception {
        var sup = createSupplier("Own Certs");

        mvc.perform(post("/api/suppliers/{id}/certificates", sup).with(token("supplier", sup))
                        .contentType(MediaType.APPLICATION_JSON).content(certJson("N-1", "2026-01-01", "2030-01-01")))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.status").value("PENDING_VERIFICATION"))
                .andExpect(jsonPath("$.materials[0]").value("COTTON"));

        var stored = jdbc.sql("SELECT materials FROM certificate WHERE supplier_id = :s").param("s", sup)
                .query((rs, n) -> List.of((String[]) rs.getArray("materials").getArray())).single();
        assertThat(stored).containsExactly("COTTON", "WOOL_BLEND");
    }

    @Test
    void supplierCannotSubmitForAnotherSupplier() throws Exception {
        var own = createSupplier("Mine");
        var other = createSupplier("Theirs");

        mvc.perform(post("/api/suppliers/{id}/certificates", other).with(token("supplier", own))
                        .contentType(MediaType.APPLICATION_JSON).content(certJson("N-2", "2026-01-01", "2030-01-01")))
                .andExpect(status().isForbidden());

        assertThat(jdbc.sql("SELECT count(*) FROM certificate WHERE supplier_id = :s").param("s", other)
                .query(Integer.class).single()).isZero();
    }

    @Test
    void submitForUnknownSupplierIs404AndForRejectedSupplierIs409() throws Exception {
        mvc.perform(post("/api/suppliers/SUP-999/certificates").with(OFFICER)
                        .contentType(MediaType.APPLICATION_JSON).content(certJson("N-3", "2026-01-01", "2030-01-01")))
                .andExpect(status().isNotFound());

        var sup = createSupplier("Rejected Ltd");
        mvc.perform(post("/api/suppliers/{id}/reject", sup).with(OFFICER).contentType(MediaType.APPLICATION_JSON)
                .content("""
                        {"reason":"no"}""")).andExpect(status().isOk());
        mvc.perform(post("/api/suppliers/{id}/certificates", sup).with(OFFICER)
                        .contentType(MediaType.APPLICATION_JSON).content(certJson("N-4", "2026-01-01", "2030-01-01")))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.type").value(Matchers.endsWith("illegal-state-transition")));
    }

    @Test
    void validToNotAfterValidFromIs400() throws Exception {
        var sup = createSupplier("Dates Ltd");

        mvc.perform(post("/api/suppliers/{id}/certificates", sup).with(OFFICER)
                        .contentType(MediaType.APPLICATION_JSON).content(certJson("N-5", "2026-06-01", "2026-01-01")))
                .andExpect(status().isBadRequest());
        mvc.perform(post("/api/suppliers/{id}/certificates", sup).with(OFFICER)
                        .contentType(MediaType.APPLICATION_JSON).content(certJson("N-5", "2026-06-01", "2026-06-01")))
                .andExpect(status().isBadRequest());
    }

    @Test
    void badMaterialCodeAndEmptyMaterialsAre400() throws Exception {
        var sup = createSupplier("Mat Ltd");
        var bad = """
                {"standard":"GOTS","certificateNumber":"M-1","issuer":"X","materials":["9cotton"],
                 "validFrom":"2026-01-01","validTo":"2030-01-01"}""";
        var none = """
                {"standard":"GOTS","certificateNumber":"M-2","issuer":"X","materials":[],
                 "validFrom":"2026-01-01","validTo":"2030-01-01"}""";

        for (var body : List.of(bad, none)) {
            mvc.perform(post("/api/suppliers/{id}/certificates", sup).with(OFFICER)
                            .contentType(MediaType.APPLICATION_JSON).content(body))
                    .andExpect(status().isBadRequest());
        }
    }

    @Test
    void sameStandardAndNumberTwiceIs409Duplicate() throws Exception {
        var sup = createSupplier("Dup Ltd");
        var other = createSupplier("Dup Other Ltd");
        submit(sup, "DUP-1");

        mvc.perform(post("/api/suppliers/{id}/certificates", other).with(OFFICER)
                        .contentType(MediaType.APPLICATION_JSON).content(certJson("DUP-1", "2026-01-01", "2030-01-01")))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.type").value(Matchers.endsWith("duplicate")));
    }

    @Test
    void rejectedCertificateNumberCanBeSubmittedAgainByAnotherSupplier() throws Exception {
        var squatter = createSupplier("Squatter Ltd");
        var real = createSupplier("Real Ltd");
        var cert = submit(squatter, "FREE-1");
        mvc.perform(post("/api/suppliers/{id}/certificates/{c}/reject", squatter, cert).with(OFFICER)
                        .contentType(MediaType.APPLICATION_JSON).content("""
                                {"reason":"not theirs"}"""))
                .andExpect(status().isOk());

        submit(real, "FREE-1");
    }

    @Test
    void officerVerifiesOnceThenConflictsAndEventReachesKafka() throws Exception {
        var sup = createSupplier("Verify Ltd");
        var cert = submit(sup, "V-1");

        mvc.perform(post("/api/suppliers/{id}/certificates/{c}/verify", sup, cert).with(OFFICER))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("VERIFIED"));
        mvc.perform(post("/api/suppliers/{id}/certificates/{c}/verify", sup, cert).with(OFFICER))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.type").value(Matchers.endsWith("illegal-state-transition")));

        // Asking for 3 and waiting out the window proves the rejected re-verify emitted nothing
        var records = KafkaOutboxITSupport.consume(kafka, sup, 3, Duration.ofSeconds(30));
        assertThat(records).hasSize(2);
        var envelope = json.readTree(records.get(1).value());
        assertThat(envelope.get("type").asString()).isEqualTo("supplier.CertificateVerified");
        assertThat(ContractSchemas.validate("supplier.CertificateVerified", 1, envelope)).isEmpty();
        assertThat(envelope.get("payload").get("certificateId").asString()).isEqualTo(cert);
        assertThat(envelope.get("payload").get("materials").get(0).asString()).isEqualTo("COTTON");
        assertThat(LocalDate.parse(envelope.get("payload").get("validTo").asString()))
                .isEqualTo(LocalDate.of(2030, 1, 1));
    }

    @Test
    void expiredCertificateFreesItsNumberForResubmission() throws Exception {
        var sup = createSupplier("Expire Free Ltd");
        var cert = submit(sup, "EXP-1");
        mvc.perform(post("/api/suppliers/{id}/certificates/{c}/verify", sup, cert).with(OFFICER))
                .andExpect(status().isOk());

        expiryJob.expireDue(LocalDate.of(2031, 1, 1));

        mvc.perform(post("/api/suppliers/{id}/certificates", sup).with(OFFICER)
                        .contentType(MediaType.APPLICATION_JSON).content(certJson("EXP-1", "2026-01-01", "2030-01-01")))
                .andExpect(status().isCreated());
    }

    @Test
    void verifyingAnAlreadyLapsedCertificateIs409CertificateExpired() throws Exception {
        var sup = createSupplier("Lapsed Ltd");
        var body = mvc.perform(post("/api/suppliers/{id}/certificates", sup).with(OFFICER)
                        .contentType(MediaType.APPLICATION_JSON).content(certJson("L-1", "2020-01-01", "2021-01-01")))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString();
        var cert = json.readTree(body).get("id").asString();

        mvc.perform(post("/api/suppliers/{id}/certificates/{c}/verify", sup, cert).with(OFFICER))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.type").value(Matchers.endsWith("certificate-expired")));
    }

    @Test
    void rejectStoresReasonAndOnlyOfficersMayVerifyOrReject() throws Exception {
        var sup = createSupplier("Reject Ltd");
        var cert = submit(sup, "R-1");

        mvc.perform(post("/api/suppliers/{id}/certificates/{c}/verify", sup, cert).with(token("supplier", sup)))
                .andExpect(status().isForbidden());
        mvc.perform(post("/api/suppliers/{id}/certificates/{c}/reject", sup, cert).with(AUDITOR)
                        .contentType(MediaType.APPLICATION_JSON).content("""
                                {"reason":"x"}"""))
                .andExpect(status().isForbidden());
        mvc.perform(post("/api/suppliers/{id}/certificates/{c}/reject", sup, cert).with(OFFICER)
                        .contentType(MediaType.APPLICATION_JSON).content("""
                                {"reason":"blurry scan"}"""))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("REJECTED"))
                .andExpect(jsonPath("$.rejectionReason").value("blurry scan"));
    }

    @Test
    void certificateOfAnotherSupplierIs404() throws Exception {
        var a = createSupplier("A Ltd");
        var b = createSupplier("B Ltd");
        var cert = submit(a, "X-1");

        mvc.perform(post("/api/suppliers/{id}/certificates/{c}/verify", b, cert).with(OFFICER))
                .andExpect(status().isNotFound());
    }

    @Test
    void listIsVisibleToOwnerOfficerAuditorButNotOtherSuppliers() throws Exception {
        var a = createSupplier("List A");
        var b = createSupplier("List B");
        submit(a, "LST-1");

        for (var viewer : List.of(token("supplier", a), OFFICER, AUDITOR)) {
            mvc.perform(get("/api/suppliers/{id}/certificates", a).with(viewer))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.length()").value(1))
                    .andExpect(jsonPath("$[0].certificateNumber").value("LST-1"));
        }
        mvc.perform(get("/api/suppliers/{id}/certificates", a).with(token("supplier", b)))
                .andExpect(status().isForbidden());
    }
}
