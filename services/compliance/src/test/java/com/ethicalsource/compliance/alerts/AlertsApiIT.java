package com.ethicalsource.compliance.alerts;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.ethicalsource.compliance.ComplianceIT;
import com.ethicalsource.compliance.rules.ParamsJson;
import com.ethicalsource.compliance.rules.RuleHit;
import com.ethicalsource.compliance.rules.RuleService;
import com.ethicalsource.compliance.rules.Violation;
import com.ethicalsource.compliance.rules.ViolationRepository;
import java.time.Instant;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.transaction.support.TransactionTemplate;

class AlertsApiIT extends ComplianceIT {

    private static final String ALERTS = "/api/compliance/alerts";
    private static final String PROBLEM = "https://errors.ethicalsource.dev/";

    @Autowired AlertRaiser raiser;
    @Autowired RuleService rules;
    @Autowired ViolationRepository violations;
    @Autowired TransactionTemplate tx;

    private Alert raise(UUID ruleId, String supplier, String key) {
        var rule = rules.get(ruleId);
        var hit = new RuleHit(supplier, key, "t", Map.of());
        var v = Violation.record(rule, false, hit, "Alert for " + supplier, new ParamsJson("{\"score\":42}"),
                UUID.randomUUID(), Instant.now());
        return tx.execute(s -> {
            violations.save(v);
            return raiser.raiseOrLink(v);
        });
    }

    private void act(Alert alert, String action, String body, int expected) throws Exception {
        mvc.perform(post(ALERTS + "/" + alert.id() + "/" + action).with(officer())
                .contentType(MediaType.APPLICATION_JSON).content(body)).andExpect(status().is(expected));
    }

    @Test
    void listFiltersByStatusAndSupplier() throws Exception {
        var a = raise(TRUST_RULE, "SUP-1", "SUP-1");
        raise(TRUST_RULE, "SUP-2", "SUP-2");
        raise(BANNED_RULE, "SUP-1", "SUP-1");
        act(a, "acknowledge", "{\"version\":0}", 200);

        mvc.perform(get(ALERTS).with(officer()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content.length()").value(3))
                .andExpect(jsonPath("$.page.totalElements").value(3))
                .andExpect(jsonPath("$.content[0].violations").doesNotExist());
        mvc.perform(get(ALERTS).param("status", "ACKNOWLEDGED").with(officer()))
                .andExpect(jsonPath("$.content.length()").value(1))
                .andExpect(jsonPath("$.content[0].id").value(a.id().toString()))
                .andExpect(jsonPath("$.content[0].ruleType").value("TRUST_SCORE_BELOW"));
        mvc.perform(get(ALERTS).param("supplierId", "SUP-1").param("severity", "CRITICAL").with(officer()))
                .andExpect(jsonPath("$.content.length()").value(1))
                .andExpect(jsonPath("$.content[0].ruleType").value("SUPPLIER_BANNED"));
        mvc.perform(get(ALERTS).param("supplierId", "SUP-3").with(officer()))
                .andExpect(jsonPath("$.content.length()").value(0));
        mvc.perform(get(ALERTS).param("supplierId", "SUP-1").with(officer()))
                .andExpect(jsonPath("$.content.length()").value(2));
    }

    @Test
    void detailShowsLinkedViolationsAndNullSupplierName() throws Exception {
        var a = raise(TRUST_RULE, "SUP-1", "SUP-1");
        raise(TRUST_RULE, "SUP-1", "SUP-1");

        mvc.perform(get(ALERTS + "/" + a.id()).with(officer()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.supplierName").doesNotExist())
                .andExpect(jsonPath("$.status").value("OPEN"))
                .andExpect(jsonPath("$.violations.length()").value(2))
                .andExpect(jsonPath("$.violations[0].evidence.score").value(42));
    }

    @Test
    void supplierNameComesFromTheView() throws Exception {
        jdbc.sql("INSERT INTO supplier_view (supplier_id, name) VALUES ('SUP-1', 'Acme Mills')").update();
        var a = raise(TRUST_RULE, "SUP-1", "SUP-1");
        mvc.perform(get(ALERTS + "/" + a.id()).with(officer()))
                .andExpect(jsonPath("$.supplierName").value("Acme Mills"));
    }

    @Test
    void unknownAlertIsNotFound() throws Exception {
        mvc.perform(get(ALERTS + "/" + UUID.randomUUID()).with(officer())).andExpect(status().isNotFound());
    }

    @Test
    void resolveWithoutNoteIsRejected() throws Exception {
        var a = raise(TRUST_RULE, "SUP-1", "SUP-1");
        mvc.perform(post(ALERTS + "/" + a.id() + "/resolve").with(officer())
                .contentType(MediaType.APPLICATION_JSON).content("{\"version\":0}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.type").value(PROBLEM + "validation-failed"));
        act(a, "dismiss", "{\"version\":0,\"note\":\"\"}", 400);
    }

    @Test
    void workflowRecordsActorAndAdvancesVersion() throws Exception {
        var a = raise(TRUST_RULE, "SUP-1", "SUP-1");
        mvc.perform(post(ALERTS + "/" + a.id() + "/acknowledge").with(officer())
                .contentType(MediaType.APPLICATION_JSON).content("{\"version\":0}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("ACKNOWLEDGED"))
                .andExpect(jsonPath("$.updatedBy").value("user-1"))
                .andExpect(jsonPath("$.version").value(1));
        mvc.perform(post(ALERTS + "/" + a.id() + "/resolve").with(officer())
                .contentType(MediaType.APPLICATION_JSON).content("{\"version\":1,\"note\":\"fixed\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("RESOLVED"))
                .andExpect(jsonPath("$.note").value("fixed"))
                .andExpect(jsonPath("$.version").value(2));
    }

    @Test
    void illegalTransitionIsAConflict() throws Exception {
        var a = raise(TRUST_RULE, "SUP-1", "SUP-1");
        act(a, "dismiss", "{\"version\":0,\"note\":\"n/a\"}", 200);
        mvc.perform(post(ALERTS + "/" + a.id() + "/acknowledge").with(officer())
                .contentType(MediaType.APPLICATION_JSON).content("{\"version\":1}"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.type").value(PROBLEM + "invalid-transition"));
    }

    @Test
    void staleVersionIsAConflict() throws Exception {
        var a = raise(TRUST_RULE, "SUP-1", "SUP-1");
        act(a, "acknowledge", "{\"version\":0}", 200);
        mvc.perform(post(ALERTS + "/" + a.id() + "/resolve").with(officer())
                .contentType(MediaType.APPLICATION_JSON).content("{\"version\":0,\"note\":\"late\"}"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.type").value(PROBLEM + "concurrent-modification"));
    }

    @Test
    void auditorAndSupplierAreForbidden() throws Exception {
        var a = raise(TRUST_RULE, "SUP-1", "SUP-1");
        mvc.perform(get(ALERTS).with(auditor("aud-1"))).andExpect(status().isForbidden());
        mvc.perform(get(ALERTS + "/" + a.id()).with(supplier("SUP-1"))).andExpect(status().isForbidden());
        mvc.perform(post(ALERTS + "/" + a.id() + "/acknowledge").with(auditor("aud-1"))
                .contentType(MediaType.APPLICATION_JSON).content("{\"version\":0}"))
                .andExpect(status().isForbidden());
        mvc.perform(post(ALERTS + "/" + a.id() + "/dismiss").with(supplier("SUP-1"))
                .contentType(MediaType.APPLICATION_JSON).content("{\"version\":0,\"note\":\"x\"}"))
                .andExpect(status().isForbidden());
    }

    @Test
    void resolvedAlertFreesTheKey() throws Exception {
        var first = raise(TRUST_RULE, "SUP-1", "SUP-1");
        var linked = raise(TRUST_RULE, "SUP-1", "SUP-1");
        assertThat(linked.id()).isEqualTo(first.id());

        act(first, "resolve", "{\"version\":0,\"note\":\"handled\"}", 200);

        var second = raise(TRUST_RULE, "SUP-1", "SUP-1");
        assertThat(second.id()).isNotEqualTo(first.id());
        assertThat(second.status()).isEqualTo(AlertStatus.OPEN);
    }
}
