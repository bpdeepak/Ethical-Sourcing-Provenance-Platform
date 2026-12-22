package com.ethicalsource.notification.inbox;

import static com.ethicalsource.notification.inbox.InboxFixtures.API;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.ethicalsource.notification.NotificationIT;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.request.RequestPostProcessor;

class InboxVisibilityIT extends NotificationIT {

    private static final String BEFORE_ALL = "{\"before\":\"2100-01-01T00:00:00Z\"}";

    @Autowired NotificationStore store;

    @Test
    void eachRoleSeesOnlyItsOwn() throws Exception {
        var officers = InboxFixtures.add(store, Audience.officers());
        var supplier = InboxFixtures.add(store, Audience.supplier("SUP-002"));
        var auditor = InboxFixtures.add(store, Audience.user("aud-1"));
        InboxFixtures.add(store, Audience.user("aud-2"));

        onlySees(officer(), officers);
        onlySees(supplier("SUP-002"), supplier);
        onlySees(auditor("aud-1"), auditor);
    }

    @Test
    void severalRolesSeeTheUnionOnce() throws Exception {
        InboxFixtures.add(store, Audience.officers());
        InboxFixtures.add(store, Audience.user("both"));

        mvc.perform(get(API).with(officerAndAuditor("both"))).andExpect(jsonPath("$.page.totalElements").value(2));
        mvc.perform(get(API + "/unread-count").with(officerAndAuditor("both")))
                .andExpect(jsonPath("$.unread").value(2));
    }

    @Test
    void someoneElsesRowLooksUnknownAndStaysUnread() throws Exception {
        var theirs = InboxFixtures.add(store, Audience.supplier("SUP-002"));

        for (var id : List.of(theirs, UUID.randomUUID())) {
            mvc.perform(post(API + "/" + id + "/read").with(supplier("SUP-003")))
                    .andExpect(status().isNotFound())
                    .andExpect(jsonPath("$.type").value("https://errors.ethicalsource.dev/not-found"));
        }
        mvc.perform(post(API + "/read-all").with(supplier("SUP-003"))
                        .contentType(MediaType.APPLICATION_JSON).content(BEFORE_ALL))
                .andExpect(status().isNoContent());
        mvc.perform(get(API + "/unread-count").with(supplier("SUP-002"))).andExpect(jsonPath("$.unread").value(1));
    }

    @Test
    void serviceTokensAreForbiddenEverywhere() throws Exception {
        var service = jwt().jwt(j -> j.subject("svc").claim("realm_access", Map.of("roles", List.of("service"))));
        List<MockHttpServletRequestBuilder> requests = List.of(
                get(API), get(API + "/unread-count"), get(API + "/preferences"),
                post(API + "/" + UUID.randomUUID() + "/read"),
                post(API + "/read-all").contentType(MediaType.APPLICATION_JSON).content(BEFORE_ALL),
                put(API + "/preferences").contentType(MediaType.APPLICATION_JSON).content("{\"emailEnabled\":true}"));
        for (var request : requests) {
            mvc.perform(request.with(service)).andExpect(status().isForbidden())
                    .andExpect(jsonPath("$.type").value("https://errors.ethicalsource.dev/forbidden"));
        }
    }

    private void onlySees(RequestPostProcessor who, UUID id) throws Exception {
        mvc.perform(get(API).with(who))
                .andExpect(jsonPath("$.page.totalElements").value(1))
                .andExpect(jsonPath("$.content[0].id").value(id.toString()));
        mvc.perform(get(API + "/unread-count").with(who)).andExpect(jsonPath("$.unread").value(1));
    }
}
