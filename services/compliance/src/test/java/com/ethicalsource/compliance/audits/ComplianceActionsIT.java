package com.ethicalsource.compliance.audits;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.ethicalsource.compliance.alerts.AlertRaiser;
import com.ethicalsource.compliance.events.EnvelopeMapper;
import com.ethicalsource.compliance.rules.ParamsJson;
import com.ethicalsource.compliance.rules.RuleHit;
import com.ethicalsource.compliance.rules.RuleService;
import com.ethicalsource.compliance.rules.Violation;
import com.ethicalsource.compliance.rules.ViolationRepository;
import com.ethicalsource.contracts.ContractSchemas;
import com.ethicalsource.platform.auditing.ActionRecorded;
import java.time.Instant;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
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
class ComplianceActionsIT extends AuditIT {

    private static final String RULES = "/api/compliance/rules";
    private static final String ALERTS = "/api/compliance/alerts";

    @Autowired ApplicationEvents events;
    @Autowired EnvelopeMapper mapper;
    @Autowired AlertRaiser raiser;
    @Autowired RuleService rules;
    @Autowired ViolationRepository violations;
    @Autowired TransactionTemplate tx;

    @BeforeEach
    void supplier() {
        supplierView("SUP-001", "APPROVED");
    }

    @ParameterizedTest
    @ValueSource(strings = {"rule.create", "rule.update", "alert.acknowledge", "alert.resolve", "alert.dismiss",
            "audit.schedule", "audit.start", "audit.add-finding", "audit.remove-finding", "audit.close",
            "audit.cancel"})
    void recordsWhoDidWhat(String action) throws Exception {
        var actor = "user-1";
        String subjectId;
        switch (action) {
            case "rule.create" -> {
                events.clear();
                subjectId = createRule();
            }
            case "rule.update" -> {
                subjectId = createRule();
                perform(json(put(RULES + "/" + subjectId), """
                        {"name":"Renamed","severity":"LOW","params":{"threshold":30},"enabled":true,"version":0}"""),
                        officer());
            }
            case "alert.acknowledge", "alert.resolve", "alert.dismiss" -> {
                subjectId = raiseAlert();
                perform(json(post(ALERTS + "/" + subjectId + "/" + action.substring("alert.".length())), """
                        {"version":0,"note":"checked"}"""), officer());
            }
            case "audit.schedule" -> {
                events.clear();
                subjectId = schedule("SUP-001");
            }
            case "audit.cancel" -> {
                subjectId = schedule("SUP-001");
                perform(json(post(AUDITS + "/" + subjectId + "/cancel"), """
                        {"reason":"postponed"}"""), officer());
            }
            default -> {
                actor = auditorId();
                var me = auditor(actor);
                subjectId = schedule("SUP-001");
                var url = AUDITS + "/" + subjectId;
                perform(post(url + "/start"), me);
                if (action.equals("audit.add-finding")) {
                    addFinding(url, me);
                } else if (action.equals("audit.remove-finding")) {
                    var findingId = addFinding(url, me);
                    perform(delete(url + "/findings/" + findingId), me);
                } else if (action.equals("audit.close")) {
                    perform(json(post(url + "/close"), """
                            {"outcome":"PASSED","summary":"All good"}"""), me);
                }
            }
        }

        var expectedSubject = subjectId;
        var expectedActor = actor;
        // Only the last call is checked: each one clears the events first.
        assertThat(recorded()).singleElement().satisfies(event -> {
            assertThat(event.action()).isEqualTo(action);
            assertThat(event.subjectType())
                    .isEqualTo(action.substring(0, action.indexOf('.')).toUpperCase(Locale.ROOT));
            assertThat(event.subjectId()).isEqualTo(expectedSubject);
            assertThat(event.actorId()).isEqualTo(expectedActor);
            var envelope = json.valueToTree(mapper.toEnvelope(event));
            assertThat(ContractSchemas.validate("actions.ActionRecorded", 1, envelope)).isEmpty();
        });
    }

    @Test
    void refusedAndIllegalCallsRecordNothing() throws Exception {
        var me = auditor(auditorId());
        var url = AUDITS + "/" + schedule("SUP-001");
        perform(post(url + "/start"), me);
        events.clear();

        mvc.perform(json(post(url + "/cancel"), """
                {"reason":"no"}""").with(me)).andExpect(status().isForbidden());
        mvc.perform(post(url + "/start").with(me)).andExpect(status().isConflict());

        assertThat(recorded()).isEmpty();
    }

    private List<ActionRecorded> recorded() {
        return events.stream(ActionRecorded.class).toList();
    }

    private String createRule() throws Exception {
        var body = perform(json(post(RULES), """
                {"type":"TRUST_SCORE_BELOW","name":"Trust below 30","severity":"HIGH","params":{"threshold":30}}"""),
                officer());
        return json.readTree(body).get("id").asString();
    }

    private String addFinding(String auditUrl, RequestPostProcessor me) throws Exception {
        var body = perform(json(post(auditUrl + "/findings"), """
                {"category":"LABOUR","severity":"MINOR","description":"No signage"}"""), me);
        return json.readTree(body).get("findings").get(0).get("id").asString();
    }

    private String raiseAlert() {
        var hit = new RuleHit("SUP-001", "key", "t", Map.of());
        var violation = Violation.record(rules.get(TRUST_RULE), false, hit, "Alert", new ParamsJson("{}"),
                UUID.randomUUID(), Instant.now());
        var alert = tx.execute(s -> {
            violations.save(violation);
            return raiser.raiseOrLink(violation);
        });
        return alert.id().toString();
    }

    private String perform(MockHttpServletRequestBuilder request, RequestPostProcessor user) throws Exception {
        events.clear();
        return mvc.perform(request.with(user)).andExpect(status().is2xxSuccessful()).andReturn().getResponse()
                .getContentAsString();
    }

    private static MockHttpServletRequestBuilder json(MockHttpServletRequestBuilder request, String body) {
        return request.contentType(MediaType.APPLICATION_JSON).content(body);
    }
}
