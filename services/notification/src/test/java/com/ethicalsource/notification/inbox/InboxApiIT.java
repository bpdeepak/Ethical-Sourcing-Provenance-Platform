package com.ethicalsource.notification.inbox;

import static com.ethicalsource.notification.inbox.InboxFixtures.API;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.ethicalsource.notification.NotificationIT;
import java.time.Instant;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.request.RequestPostProcessor;
import tools.jackson.databind.JsonNode;

class InboxApiIT extends NotificationIT {

    @Autowired NotificationStore store;

    @Test
    void listsNewestFirstWithEveryFieldAndPages() throws Exception {
        var older = InboxFixtures.add(store, Audience.officers());
        var newer = InboxFixtures.add(store, Audience.officers());
        createdAt(older, "2026-02-01T00:00:00Z");
        createdAt(newer, "2026-02-02T00:00:00Z");

        mvc.perform(get(API).with(officer()))
                .andExpect(jsonPath("$.content[0].id").value(newer.toString()))
                .andExpect(jsonPath("$.content[1].id").value(older.toString()))
                .andExpect(jsonPath("$.content[0].kind").value("ALERT_RAISED"))
                .andExpect(jsonPath("$.content[0].severity").value("HIGH"))
                .andExpect(jsonPath("$.content[0].title").value("title"))
                .andExpect(jsonPath("$.content[0].body").value("body"))
                .andExpect(jsonPath("$.content[0].subjectType").value("alert"))
                .andExpect(jsonPath("$.content[0].subjectId").value("A-1"))
                .andExpect(jsonPath("$.content[0].supplierId").value("SUP-002"))
                .andExpect(jsonPath("$.content[0].occurredAt").value("2026-01-01T00:00:00Z"))
                .andExpect(jsonPath("$.content[0].createdAt").value("2026-02-02T00:00:00Z"))
                .andExpect(jsonPath("$.content[0].read").value(false));
        mvc.perform(get(API).param("size", "1").param("page", "1").with(officer()))
                .andExpect(jsonPath("$.content[0].id").value(older.toString()))
                .andExpect(jsonPath("$.page.totalElements").value(2));
    }

    @Test
    void tiedRowsKeepAStableOrderAcrossPages() throws Exception {
        for (int i = 0; i < 3; i++) {
            createdAt(InboxFixtures.add(store, Audience.officers()), "2026-02-01T00:00:00Z");
        }
        var all = list(officer(), "").path("content");
        for (int page = 0; page < 3; page++) {
            var one = list(officer(), "?size=1&page=" + page).path("content").get(0);
            assertThat(one.path("id")).isEqualTo(all.get(page).path("id"));
        }
    }

    @Test
    void markingReadIsRepeatableAndPerUser() throws Exception {
        var id = InboxFixtures.add(store, Audience.officers());

        mvc.perform(post(API + "/" + id + "/read").with(officer())).andExpect(status().isNoContent());
        mvc.perform(post(API + "/" + id + "/read").with(officer())).andExpect(status().isNoContent());

        assertThat(unread(officer())).isZero();
        assertThat(list(officer(), "?unread=true").path("content")).isEmpty();
        assertThat(list(officer(), "").path("content").get(0).path("read").asBoolean()).isTrue();
        // the multi-role second officer
        var other = officerAndAuditor("user-2");
        assertThat(unread(other)).isEqualTo(1);
        assertThat(list(other, "?unread=true").path("content")).hasSize(1);
    }

    @Test
    void readAllIncludesTheBoundaryRowAndLeavesNewerOnesUnread() throws Exception {
        InboxFixtures.add(store, Audience.officers());
        var seen = list(officer(), "").path("content").get(0).path("createdAt").asString();
        // millisecond values survive any client's date type
        assertThat(Instant.parse(seen).getNano() % 1_000_000).isZero();
        var later = InboxFixtures.add(store, Audience.officers());
        createdAt(later, Instant.parse(seen).plusMillis(1).toString());

        mvc.perform(post(API + "/read-all").with(officer())
                        .contentType(MediaType.APPLICATION_JSON).content("{\"before\":\"" + seen + "\"}"))
                .andExpect(status().isNoContent());

        var unread = list(officer(), "?unread=true").path("content");
        assertThat(unread).hasSize(1);
        assertThat(unread.get(0).path("id").asString()).isEqualTo(later.toString());
    }

    @Test
    void readAllWithoutBeforeIsRejected() throws Exception {
        mvc.perform(post(API + "/read-all").with(officer()).contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.type").value("https://errors.ethicalsource.dev/validation-failed"));
    }

    @Test
    void pagesAreLimited() throws Exception {
        mvc.perform(get(API).param("size", "101").with(officer())).andExpect(status().isBadRequest());
        mvc.perform(get(API).param("page", "-1").with(officer())).andExpect(status().isBadRequest());
        mvc.perform(get(API).param("size", "100").with(officer())).andExpect(status().isOk());
    }

    private void createdAt(UUID id, String instant) {
        jdbc.sql("UPDATE notification SET created_at = cast(:at AS timestamptz) WHERE id = :id")
                .param("at", instant).param("id", id).update();
    }

    private JsonNode list(RequestPostProcessor who, String query) throws Exception {
        return json.readTree(mvc.perform(get(API + query).with(who))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString());
    }

    private long unread(RequestPostProcessor who) throws Exception {
        return json.readTree(mvc.perform(get(API + "/unread-count").with(who))
                .andReturn().getResponse().getContentAsString()).path("unread").asLong();
    }
}
