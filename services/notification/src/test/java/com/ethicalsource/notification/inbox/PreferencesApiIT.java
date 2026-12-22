package com.ethicalsource.notification.inbox;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.ethicalsource.notification.NotificationIT;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.RequestPostProcessor;

class PreferencesApiIT extends NotificationIT {

    private static final String URL = InboxFixtures.API + "/preferences";

    @Autowired PreferenceService preferences;

    @Test
    void defaultsWithoutASavedRow() throws Exception {
        mvc.perform(get(URL).with(officer()))
                .andExpect(jsonPath("$.emailEnabled").value(true))
                .andExpect(jsonPath("$.minSeverity").value("HIGH"));
        mvc.perform(get(URL).with(supplier("SUP-002")))
                .andExpect(jsonPath("$.emailEnabled").value(true))
                .andExpect(jsonPath("$.minSeverity").isEmpty());
        assertThat(preferences.forUser("nobody")).isEqualTo(new Preference(true, Severity.HIGH));
    }

    @Test
    void officerSavesAndOverwrites() throws Exception {
        save(officer(), "{\"emailEnabled\":false,\"minSeverity\":\"LOW\"}").andExpect(status().isOk());
        save(officer(), "{\"emailEnabled\":false,\"minSeverity\":\"CRITICAL\"}")
                .andExpect(jsonPath("$.minSeverity").value("CRITICAL"));
        mvc.perform(get(URL).with(officer()))
                .andExpect(jsonPath("$.emailEnabled").value(false))
                .andExpect(jsonPath("$.minSeverity").value("CRITICAL"));

        // null means the default, as the whole preference is replaced
        save(officer(), "{\"emailEnabled\":true,\"minSeverity\":null}")
                .andExpect(jsonPath("$.minSeverity").value("HIGH"));
    }

    @Test
    void nonOfficerSavesEmailOnly() throws Exception {
        save(auditor("aud-1"), "{\"emailEnabled\":false,\"minSeverity\":null}")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.emailEnabled").value(false))
                .andExpect(jsonPath("$.minSeverity").isEmpty());
        assertThat(preferences.forUser("aud-1").emailEnabled()).isFalse();
    }

    @Test
    void invalidBodiesAreRejected() throws Exception {
        save(supplier("SUP-002"), "{\"emailEnabled\":true,\"minSeverity\":\"LOW\"}")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.type").value("https://errors.ethicalsource.dev/validation-failed"));
        save(officer(), "{}").andExpect(status().isBadRequest());
        save(officer(), "{\"emailEnabled\":true,\"minSeverity\":\"URGENT\"}").andExpect(status().isBadRequest());
        assertThat(jdbc.sql("SELECT count(*) FROM preference").query(Long.class).single()).isZero();
    }

    private ResultActions save(RequestPostProcessor who, String body) throws Exception {
        return mvc.perform(put(URL).with(who).contentType(MediaType.APPLICATION_JSON).content(body));
    }
}
