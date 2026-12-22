package com.ethicalsource.compliance.audits;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.request.RequestPostProcessor;

class AuditsApiIT extends AuditIT {

    @Test
    void officerSchedulesAndAuditScheduledIsPublished() throws Exception {
        supplierView("SUP-001", "APPROVED");
        var id = schedule("SUP-001");

        mvc.perform(get(AUDITS + "/" + id).with(officer()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("SCHEDULED"))
                .andExpect(jsonPath("$.supplierName").value("Acme Mill"))
                .andExpect(jsonPath("$.auditorId").value(auditorId()));
        await().untilAsserted(() -> assertThat(eventsOfType("compliance.AuditScheduled"))
                .anySatisfy(e -> {
                    assertThat(e.get("subject").asString()).isEqualTo("SUP-001");
                    assertThat(e.get("payload").get("auditId").asString()).isEqualTo(id);
                }));
    }

    @Test
    void standardsWithDigitsCanBeScheduled() throws Exception {
        supplierView("SUP-001", "APPROVED");
        var body = scheduleBody("SUP-001", auditorId(), LocalDate.now().plusDays(7)).replace("SMETA", "SA8000");

        mvc.perform(post(AUDITS).with(officer()).contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isCreated());
        await().untilAsserted(() -> assertThat(eventsOfType("compliance.AuditScheduled"))
                .anySatisfy(e -> assertThat(e.get("payload").get("standard").asString()).isEqualTo("SA8000")));
    }

    @Test
    void unknownOrRejectedSupplierIsUnprocessable() throws Exception {
        supplierView("SUP-002", "REJECTED");
        for (var supplier : List.of("SUP-001", "SUP-002")) {
            mvc.perform(post(AUDITS).with(officer()).contentType(MediaType.APPLICATION_JSON)
                    .content(scheduleBody(supplier, auditorId(), LocalDate.now().plusDays(7))))
                    .andExpect(status().isUnprocessableContent())
                    .andExpect(jsonPath("$.type").value(PROBLEM + "unknown-supplier"));
        }
    }

    @Test
    void nonAuditorAssigneeAndPastDueDateAreUnprocessable() throws Exception {
        supplierView("SUP-001", "APPROVED");
        mvc.perform(post(AUDITS).with(officer()).contentType(MediaType.APPLICATION_JSON)
                .content(scheduleBody("SUP-001", UUID.randomUUID().toString(), LocalDate.now().plusDays(7))))
                .andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.type").value(PROBLEM + "not-an-auditor"));
        mvc.perform(post(AUDITS).with(officer()).contentType(MediaType.APPLICATION_JSON)
                .content(scheduleBody("SUP-001", auditorId(), LocalDate.now(ZoneOffset.UTC).minusDays(1))))
                .andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.type").value(PROBLEM + "validation-failed"));
    }

    @Test
    void overlongTextIsRejected() throws Exception {
        supplierView("SUP-001", "APPROVED");
        var id = schedule("SUP-001");
        var url = AUDITS + "/" + id;
        var me = auditor(auditorId());
        mvc.perform(post(url + "/start").with(me)).andExpect(status().isOk());
        var over500 = "x".repeat(501);
        var over2000 = "x".repeat(2001);

        rejected(AUDITS, officer(), scheduleBody("SUP-001", auditorId(), LocalDate.now().plusDays(7))
                .replace("Labour practices", over500));
        rejected(url + "/findings", me,
                "{\"category\":\"LABOUR\",\"severity\":\"MINOR\",\"description\":\"" + over2000 + "\"}");
        rejected(url + "/findings", me, "{\"category\":\"LABOUR\",\"severity\":\"MINOR\",\"description\":\"x\","
                + "\"evidence\":\"" + over2000 + "\"}");
        rejected(url + "/close", me, "{\"outcome\":\"PASSED\",\"summary\":\"" + over2000 + "\"}");
        rejected(url + "/cancel", officer(), "{\"reason\":\"" + over500 + "\"}");
    }

    private void rejected(String url, RequestPostProcessor user, String body) throws Exception {
        mvc.perform(post(url).with(user).contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.type").value(PROBLEM + "validation-failed"));
    }

    @Test
    void auditorRunsTheAuditAndFailedCloseReportsCounts() throws Exception {
        supplierView("SUP-001", "APPROVED");
        var id = schedule("SUP-001");
        var me = auditor(auditorId());
        var url = AUDITS + "/" + id;

        mvc.perform(post(url + "/start").with(me)).andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("IN_PROGRESS"));
        mvc.perform(post(url + "/findings").with(me).contentType(MediaType.APPLICATION_JSON)
                .content("{\"category\":\"LABOUR\",\"severity\":\"CRITICAL\",\"description\":\"Forced overtime\"}"))
                .andExpect(status().isCreated());
        mvc.perform(post(url + "/findings").with(me).contentType(MediaType.APPLICATION_JSON)
                .content("{\"category\":\"HEALTH_SAFETY\",\"severity\":\"MAJOR\",\"description\":\"Blocked exit\","
                        + "\"evidence\":\"photo-12\"}"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.findings.length()").value(2));

        mvc.perform(post(url + "/close").with(me).contentType(MediaType.APPLICATION_JSON)
                .content("{\"outcome\":\"PASSED\",\"summary\":\"ok\"}"))
                .andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.type").value(PROBLEM + "outcome-not-allowed"));
        mvc.perform(post(url + "/close").with(me).contentType(MediaType.APPLICATION_JSON)
                .content("{\"outcome\":\"FAILED\",\"summary\":\"serious\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("CLOSED"))
                .andExpect(jsonPath("$.outcome").value("FAILED"));
        mvc.perform(post(url + "/start").with(me)).andExpect(status().isConflict())
                .andExpect(jsonPath("$.type").value(PROBLEM + "invalid-transition"));

        await().untilAsserted(() -> assertThat(eventsOfType("compliance.AuditClosed")).anySatisfy(e -> {
            var payload = e.get("payload");
            assertThat(payload.get("auditId").asString()).isEqualTo(id);
            assertThat(payload.get("outcome").asString()).isEqualTo("FAILED");
            assertThat(payload.get("findings").get("minor").asInt()).isZero();
            assertThat(payload.get("findings").get("major").asInt()).isEqualTo(1);
            assertThat(payload.get("findings").get("critical").asInt()).isEqualTo(1);
        }));
    }

    @Test
    void fiftyFirstFindingIsRejected() throws Exception {
        supplierView("SUP-001", "APPROVED");
        var id = schedule("SUP-001");
        var me = auditor(auditorId());
        mvc.perform(post(AUDITS + "/" + id + "/start").with(me)).andExpect(status().isOk());
        for (int i = 0; i < 50; i++) {
            mvc.perform(post(AUDITS + "/" + id + "/findings").with(me).contentType(MediaType.APPLICATION_JSON)
                    .content(FINDING)).andExpect(status().isCreated());
        }
        mvc.perform(post(AUDITS + "/" + id + "/findings").with(me).contentType(MediaType.APPLICATION_JSON)
                .content(FINDING))
                .andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.type").value(PROBLEM + "validation-failed"));
    }

    @Test
    void officerCancelsAnInProgressAuditAndFindingsCanBeDeleted() throws Exception {
        supplierView("SUP-001", "APPROVED");
        var id = schedule("SUP-001");
        var me = auditor(auditorId());
        var url = AUDITS + "/" + id;
        mvc.perform(post(url + "/start").with(me)).andExpect(status().isOk());
        var added = mvc.perform(post(url + "/findings").with(me).contentType(MediaType.APPLICATION_JSON)
                .content(FINDING)).andReturn().getResponse().getContentAsString();
        var findingId = json.readTree(added).get("findings").get(0).get("id").asString();

        mvc.perform(delete(url + "/findings/" + findingId).with(me))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.findings.length()").value(0));
        mvc.perform(post(url + "/cancel").with(officer()).contentType(MediaType.APPLICATION_JSON)
                .content("{\"reason\":\"supplier closed\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("CANCELLED"));
    }
}
