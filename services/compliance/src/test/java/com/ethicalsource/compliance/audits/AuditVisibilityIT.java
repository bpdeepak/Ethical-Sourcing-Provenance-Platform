package com.ethicalsource.compliance.audits;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.nullValue;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.request.RequestPostProcessor;

class AuditVisibilityIT extends AuditIT {

    @Test
    void anotherAuditorSeesNothing() throws Exception {
        supplierView("SUP-002", "APPROVED");
        var id = schedule("SUP-002");
        var other = auditor("someone-else");
        var url = AUDITS + "/" + id;

        mvc.perform(get(url).with(other)).andExpect(status().isNotFound());
        mvc.perform(post(url + "/start").with(other)).andExpect(status().isNotFound());
        mvc.perform(post(url + "/findings").with(other).contentType(MediaType.APPLICATION_JSON).content(FINDING))
                .andExpect(status().isNotFound());
        mvc.perform(post(url + "/close").with(other).contentType(MediaType.APPLICATION_JSON)
                .content("{\"outcome\":\"FAILED\",\"summary\":\"s\"}"))
                .andExpect(status().isNotFound());
        mvc.perform(get(AUDITS).with(other)).andExpect(jsonPath("$.content.length()").value(0));
    }

    @Test
    void supplierSeesOwnAuditWithoutFindingsAndNotOthers() throws Exception {
        supplierView("SUP-002", "APPROVED");
        supplierView("SUP-003", "APPROVED");
        var id = schedule("SUP-002");
        var url = AUDITS + "/" + id;

        var body = mvc.perform(get(url).with(supplier("SUP-002"))).andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        var findings = json.readTree(body).path("findings");
        assertThat(findings.isNull() || findings.isMissingNode()).isTrue();
        mvc.perform(get(url).with(supplier("SUP-003"))).andExpect(status().isNotFound());
        mvc.perform(get(AUDITS).with(supplier("SUP-003"))).andExpect(jsonPath("$.content.length()").value(0));
    }

    @Test
    void officerListFiltersByStatus() throws Exception {
        supplierView("SUP-002", "APPROVED");
        schedule("SUP-002");
        var started = schedule("SUP-002");
        mvc.perform(post(AUDITS + "/" + started + "/start").with(auditor(auditorId()))).andExpect(status().isOk());

        mvc.perform(get(AUDITS).with(officer())).andExpect(jsonPath("$.content.length()").value(2));
        mvc.perform(get(AUDITS).param("status", "IN_PROGRESS").with(officer()))
                .andExpect(jsonPath("$.content.length()").value(1))
                .andExpect(jsonPath("$.content[0].id").value(started));
    }

    @Test
    void officerWhoIsAlsoAnAuditorCannotActOnSomeoneElsesAudit() throws Exception {
        supplierView("SUP-002", "APPROVED");
        var id = schedule("SUP-002");
        mvc.perform(post(AUDITS + "/" + id + "/start").with(auditor(auditorId()))).andExpect(status().isOk());
        var dual = officerAndAuditor("someone-else");
        var url = AUDITS + "/" + id;

        mvc.perform(post(url + "/findings").with(dual).contentType(MediaType.APPLICATION_JSON).content(FINDING))
                .andExpect(status().isNotFound());
        mvc.perform(post(url + "/close").with(dual).contentType(MediaType.APPLICATION_JSON)
                .content("{\"outcome\":\"FAILED\",\"summary\":\"s\"}"))
                .andExpect(status().isNotFound());
    }

    @Test
    void supplierSeesFindingsOnlyOnceTheAuditIsClosed() throws Exception {
        assertFindingsAppearOnlyOnceClosed(supplier("SUP-002"));
    }

    @Test
    void anAuditorWhoBelongsToTheAuditedSupplierSeesFindingsOnlyOnceClosed() throws Exception {
        assertFindingsAppearOnlyOnceClosed(jwt().jwt(j -> j.subject("someone-else").claim("supplier_id", "SUP-002")
                .claim("realm_access", Map.of("roles", List.of("auditor", "supplier")))));
    }

    private void assertFindingsAppearOnlyOnceClosed(RequestPostProcessor reader) throws Exception {
        supplierView("SUP-002", "APPROVED");
        var url = AUDITS + "/" + schedule("SUP-002");
        var assigned = auditor(auditorId());
        mvc.perform(post(url + "/start").with(assigned)).andExpect(status().isOk());
        mvc.perform(post(url + "/findings").with(assigned).contentType(MediaType.APPLICATION_JSON).content(FINDING))
                .andExpect(status().is2xxSuccessful());

        mvc.perform(get(url).with(assigned)).andExpect(jsonPath("$.findings.length()").value(1));
        mvc.perform(get(url).with(reader)).andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("IN_PROGRESS"))
                .andExpect(jsonPath("$.findings").value(nullValue()));

        mvc.perform(post(url + "/close").with(assigned).contentType(MediaType.APPLICATION_JSON)
                .content("{\"outcome\":\"FAILED\",\"summary\":\"s\"}"))
                .andExpect(status().isOk());
        mvc.perform(get(url).with(reader)).andExpect(status().isOk())
                .andExpect(jsonPath("$.findings.length()").value(1));
    }
}
