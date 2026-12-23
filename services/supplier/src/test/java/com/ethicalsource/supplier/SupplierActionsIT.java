package com.ethicalsource.supplier;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.ethicalsource.contracts.ContractSchemas;
import com.ethicalsource.platform.auditing.ActionRecorded;
import com.ethicalsource.platform.security.CurrentUser;
import com.ethicalsource.platform.security.Role;
import com.ethicalsource.supplier.events.EnvelopeMapper;
import com.ethicalsource.supplier.events.KafkaOutboxITSupport;
import com.ethicalsource.supplier.supplier.SupplierService;
import com.ethicalsource.supplier.supplier.TrustInput.CertificateExpiredInput;
import com.ethicalsource.supplier.trust.TrustScoreService;
import java.time.Duration;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.test.context.event.ApplicationEvents;
import org.springframework.test.context.event.RecordApplicationEvents;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.request.RequestPostProcessor;
import org.springframework.transaction.support.TransactionTemplate;

@RecordApplicationEvents
class SupplierActionsIT extends SupplierOutboxIT {

    @Autowired ApplicationEvents events;
    @Autowired EnvelopeMapper mapper;
    @Autowired SupplierService suppliers;
    @Autowired TrustScoreService trustScores;
    @Autowired TransactionTemplate transaction;

    @ParameterizedTest
    @ValueSource(strings = {"supplier.register", "supplier.approve", "supplier.reject", "supplier.ban",
            "supplier.reinstate", "supplier.update-profile", "supplier.add-site", "supplier.update-site",
            "supplier.remove-site", "certificate.submit", "certificate.verify", "certificate.reject"})
    void recordsWhoDidWhat(String action) throws Exception {
        var supplierId = action.equals("supplier.register") ? null : createSupplier("Acme Textiles");
        var subjectType = "SUPPLIER";
        var subjectId = supplierId;
        switch (action) {
            case "supplier.register" -> {
                events.clear();
                subjectId = createSupplier("Acme Textiles");
            }
            case "supplier.approve" -> perform(post("/api/suppliers/{id}/approve", supplierId), OFFICER);
            case "supplier.reject" -> perform(json(post("/api/suppliers/{id}/reject", supplierId), REASON), OFFICER);
            case "supplier.ban" -> {
                approve(supplierId);
                perform(json(post("/api/suppliers/{id}/ban", supplierId), REASON), OFFICER);
            }
            case "supplier.reinstate" -> {
                approve(supplierId);
                perform(json(post("/api/suppliers/{id}/ban", supplierId), REASON), OFFICER);
                perform(json(post("/api/suppliers/{id}/reinstate", supplierId), REASON), OFFICER);
            }
            case "supplier.update-profile" -> perform(json(put("/api/suppliers/{id}/profile", supplierId), """
                    {"name":"Acme Mills","contactEmail":"b@acme.example"}"""), OFFICER);
            case "supplier.add-site" -> addSite(supplierId);
            case "supplier.update-site" -> {
                var siteId = addSite(supplierId);
                perform(json(put("/api/suppliers/{id}/sites/{siteId}", supplierId, siteId), SITE), OFFICER);
            }
            case "supplier.remove-site" -> {
                var siteId = addSite(supplierId);
                perform(delete("/api/suppliers/{id}/sites/{siteId}", supplierId, siteId), OFFICER);
            }
            default -> {
                subjectType = "CERTIFICATE";
                subjectId = submit(supplierId);
                if (!action.equals("certificate.submit")) {
                    var url = "/api/suppliers/{id}/certificates/{certId}/"
                            + action.substring("certificate.".length());
                    perform(json(post(url, supplierId, subjectId), REASON), OFFICER);
                }
            }
        }

        // Only the last call is checked: each helper above clears the events first.
        var recorded = recorded();
        assertThat(recorded).singleElement().satisfies(event -> {
            assertThat(event.action()).isEqualTo(action);
            assertThat(event.actorId()).isEqualTo("user-1");
        });
        assertThat(recorded.getFirst().subjectType()).isEqualTo(subjectType);
        assertThat(recorded.getFirst().subjectId()).isEqualTo(subjectId);
        var envelope = json.valueToTree(mapper.toEnvelope(recorded.getFirst()));
        assertThat(ContractSchemas.validate("actions.ActionRecorded", 1, envelope)).isEmpty();
    }

    @Test
    void refusedAndIllegalCallsRecordNothing() throws Exception {
        var id = createSupplier("Refused Textiles");
        approve(id);
        events.clear();

        mvc.perform(json(post("/api/suppliers/{id}/ban", id), REASON).with(AUDITOR)).andExpect(status().isForbidden());
        mvc.perform(post("/api/suppliers/{id}/approve", id).with(OFFICER)).andExpect(status().isConflict());

        assertThat(recorded()).isEmpty();
    }

    @Test
    void automaticBanRecordsNothing() throws Exception {
        var id = createSupplier("Failing Textiles");
        approve(id);
        jdbc.sql("UPDATE supplier SET trust_score = 40 WHERE id = :id").param("id", id).update();
        events.clear();

        trustScores.apply(id, new CertificateExpiredInput(), "Certificate expired", UUID.randomUUID());

        assertThat(jdbc.sql("SELECT status FROM supplier WHERE id = :id").param("id", id).query(String.class)
                .single()).isEqualTo("BANNED");
        assertThat(recorded()).isEmpty();
    }

    @Test
    void actionReachesTheActionsTopicKeyedBySubject() throws Exception {
        var id = createSupplier("Published Textiles");

        var records = KafkaOutboxITSupport.consume(KAFKA, "actions.events.v1", id, 1, Duration.ofSeconds(30));

        assertThat(records).singleElement().satisfies(record -> {
            var envelope = json.readTree(record.value());
            assertThat(ContractSchemas.validate("actions.ActionRecorded", 1, envelope)).isEmpty();
            assertThat(envelope.get("subject").asString()).isEqualTo(id);
            assertThat(envelope.get("payload").get("action").asString()).isEqualTo("supplier.register");
        });
    }

    @Test
    void rolledBackActionLeavesNoOutboxRecord() throws Exception {
        var id = createSupplier("Undone Textiles");
        var before = outboxRecords(id);
        var officer = new CurrentUser("user-1", Set.of(Role.OFFICER), null);

        transaction.executeWithoutResult(status -> {
            suppliers.approve(officer, id);
            status.setRollbackOnly();
        });

        assertThat(statusOf(id)).isEqualTo("PENDING");
        assertThat(outboxRecords(id)).isEqualTo(before);
    }

    @Test
    void failedOutboxWriteRollsTheActionBack() throws Exception {
        var id = createSupplier("Unstored Textiles");
        var before = outboxRecords(id);
        jdbc.sql("""
                CREATE FUNCTION refuse_actions() RETURNS trigger LANGUAGE plpgsql
                AS $$ BEGIN RAISE EXCEPTION 'outbox refused'; END $$""").update();
        jdbc.sql("""
                CREATE TRIGGER refuse_actions BEFORE INSERT ON outbox_record FOR EACH ROW
                WHEN (NEW.record_type LIKE '%ActionRecorded') EXECUTE FUNCTION refuse_actions()""").update();
        try {
            mvc.perform(post("/api/suppliers/{id}/approve", id).with(OFFICER))
                    .andExpect(status().isInternalServerError());
        } finally {
            jdbc.sql("DROP FUNCTION refuse_actions CASCADE").update();
        }

        assertThat(statusOf(id)).isEqualTo("PENDING");
        assertThat(outboxRecords(id)).isEqualTo(before);
    }

    private static final String REASON = """
            {"reason":"checked"}""";
    private static final String SITE = """
            {"name":"Mill 1","kind":"FACTORY","latitude":12.9,"longitude":77.5}""";

    private List<ActionRecorded> recorded() {
        return events.stream(ActionRecorded.class).toList();
    }

    private String statusOf(String id) {
        return jdbc.sql("SELECT status FROM supplier WHERE id = :id").param("id", id).query(String.class).single();
    }

    private long outboxRecords(String key) {
        return jdbc.sql("SELECT count(*) FROM outbox_record WHERE record_key = :key").param("key", key)
                .query(Long.class).single();
    }

    private static MockHttpServletRequestBuilder json(MockHttpServletRequestBuilder request, String body) {
        return request.contentType(MediaType.APPLICATION_JSON).content(body);
    }

    private String perform(MockHttpServletRequestBuilder request, RequestPostProcessor user) throws Exception {
        events.clear();
        return mvc.perform(request.with(user)).andExpect(status().is2xxSuccessful()).andReturn().getResponse()
                .getContentAsString();
    }

    private String addSite(String supplierId) throws Exception {
        var body = perform(json(post("/api/suppliers/{id}/sites", supplierId), SITE), OFFICER);
        return json.readTree(body).get("id").asString();
    }

    private String submit(String supplierId) throws Exception {
        var body = perform(json(post("/api/suppliers/{id}/certificates", supplierId), """
                {"standard":"GOTS","certificateNumber":"%s","issuer":"Control Union","materials":["COTTON"],
                 "validFrom":"2026-01-01","validTo":"2030-01-01"}""".formatted(UUID.randomUUID())), OFFICER);
        return json.readTree(body).get("id").asString();
    }
}
