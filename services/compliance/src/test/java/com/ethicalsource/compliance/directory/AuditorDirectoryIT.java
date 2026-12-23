package com.ethicalsource.compliance.directory;

import static com.github.tomakehurst.wiremock.client.WireMock.aResponse;
import static com.github.tomakehurst.wiremock.client.WireMock.equalTo;
import static com.github.tomakehurst.wiremock.client.WireMock.okJson;
import static com.github.tomakehurst.wiremock.client.WireMock.urlPathEqualTo;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.ethicalsource.compliance.ComplianceIT;
import com.ethicalsource.platform.web.PlatformException;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.stream.IntStream;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.util.LinkedMultiValueMap;
import org.springframework.web.client.RestClient;

class AuditorDirectoryIT extends ComplianceIT {

    private static final String AUDITORS = "/api/compliance/auditors";

    @Autowired AuditorDirectory directory;
    @Autowired KeycloakAdminEndpoint endpoint;
    @Autowired KeycloakAdminClient client;
    @Autowired KeycloakProperties props;
    @Value("${esp.keycloak.admin-url}") String keycloakUrl;

    private String realUrl;

    @BeforeEach
    void remember() {
        realUrl = endpoint.url();
        directory.invalidate();
    }

    @AfterEach
    void restore() {
        endpoint.use(realUrl);
        directory.invalidate();
    }

    @Test
    void listContainsTheDemoAuditor() {
        var auditors = directory.list();

        assertThat(auditors).anySatisfy(a -> {
            assertThat(a.username()).isEqualTo("auditor@demo.esp");
            // Audits store this id, so it must survive a re-created Keycloak
            assertThat(a.id()).isEqualTo("a2000000-0000-4000-8000-000000000001");
            assertThat(a.displayName()).isEqualTo("Alex Auditor");
        });
        assertThat(auditors).noneMatch(a -> a.username().equals("officer@demo.esp"));
    }

    @Test
    void disabledUsersAreLeftOutAndDoNotShiftTheNextPage() {
        stubPage(0, IntStream.range(0, 100).mapToObj(i -> user("u-" + i, i != 7)).toList());
        stubPage(100, List.of(user("u-100", true), user("u-101", false)));
        endpoint.use(WIREMOCK.baseUrl());

        assertThat(directory.list()).extracting(Auditor::id)
                .hasSize(100).contains("u-100").doesNotContain("u-7", "u-101");
        assertThatThrownBy(() -> directory.require("u-7")).isInstanceOf(NotAnAuditorException.class);
    }

    private static String user(String id, boolean enabled) {
        return "{\"id\":\"%s\",\"username\":\"%s\",\"enabled\":%s}".formatted(id, id, enabled);
    }

    private static void stubPage(int first, List<String> users) {
        WIREMOCK.stubFor(com.github.tomakehurst.wiremock.client.WireMock.get(urlPathEqualTo("/admin/realms/esp/roles/auditor/users"))
                .withQueryParam("first", equalTo(String.valueOf(first)))
                .willReturn(okJson("[" + String.join(",", users) + "]")));
    }

    @Test
    void requireAcceptsAnAuditorAndRejectsAnOfficer() {
        var auditor = directory.list().stream().filter(a -> a.username().equals("auditor@demo.esp")).findFirst()
                .orElseThrow();
        assertThat(directory.require(auditor.id())).isEqualTo(auditor);

        assertThatThrownBy(() -> directory.require(userId("officer@demo.esp")))
                .isInstanceOfSatisfying(PlatformException.class, e -> {
                    assertThat(e.status()).isEqualTo(HttpStatus.UNPROCESSABLE_CONTENT);
                    assertThat(e.errorType()).isEqualTo("not-an-auditor");
                });
        assertThatThrownBy(() -> directory.require("no-such-user"))
                .isInstanceOf(NotAnAuditorException.class);
    }

    @Test
    void officerListsAuditorsButSupplierAndAuditorAreForbidden() throws Exception {
        mvc.perform(get(AUDITORS).with(officer()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[?(@.username=='auditor@demo.esp')].displayName").value("Alex Auditor"))
                .andExpect(jsonPath("$[0].id").isNotEmpty());
        mvc.perform(get(AUDITORS).with(supplier("SUP-001"))).andExpect(status().isForbidden());
        mvc.perform(get(AUDITORS).with(auditor("a-1"))).andExpect(status().isForbidden());
    }

    @Test
    void keycloakServerErrorIsServiceUnavailableWithRetryAfter() throws Exception {
        WIREMOCK.stubFor(com.github.tomakehurst.wiremock.client.WireMock.get(urlPathEqualTo("/admin/realms/esp/roles/auditor/users"))
                .willReturn(aResponse().withStatus(500)));
        endpoint.use(WIREMOCK.baseUrl());

        mvc.perform(get(AUDITORS).with(officer()))
                .andExpect(status().isServiceUnavailable())
                .andExpect(header().string("Retry-After", "5"))
                .andExpect(jsonPath("$.type").value("https://errors.ethicalsource.dev/directory-unavailable"));
    }

    @Test
    void unreachableKeycloakIsServiceUnavailable() {
        endpoint.use("http://localhost:1");

        assertThatThrownBy(directory::list).isInstanceOf(DirectoryUnavailableException.class);
    }

    @Test
    void listIsCachedBetweenCalls() {
        directory.list();
        endpoint.use("http://localhost:1");

        assertThat(directory.list()).isNotEmpty();
    }

    @Test
    void anOutageServesTheLastListForAnHourButNeverGuessesUnknownIds() {
        var clock = new TickingClock();
        var cached = new AuditorDirectory(client, props, clock);
        var loaded = cached.list();
        WIREMOCK.stubFor(com.github.tomakehurst.wiremock.client.WireMock.get(urlPathEqualTo("/admin/realms/esp/roles/auditor/users"))
                .willReturn(aResponse().withStatus(500)));
        endpoint.use(WIREMOCK.baseUrl());

        clock.advance(Duration.ofMinutes(59));
        assertThat(cached.list()).isEqualTo(loaded);
        assertThatThrownBy(() -> cached.require("no-such-user")).isInstanceOf(DirectoryUnavailableException.class);

        clock.advance(Duration.ofMinutes(1));
        assertThatThrownBy(cached::list).isInstanceOf(DirectoryUnavailableException.class);
    }

    private static final class TickingClock extends Clock {
        private Instant now = Instant.now();

        void advance(Duration by) {
            now = now.plus(by);
        }

        @Override
        public Instant instant() {
            return now;
        }

        @Override
        public ZoneId getZone() {
            return ZoneOffset.UTC;
        }

        @Override
        public Clock withZone(ZoneId zone) {
            return this;
        }
    }

    // Looks the id up with the master admin, since the app's own client may only list auditors.
    private String userId(String username) {
        var form = new LinkedMultiValueMap<String, String>();
        form.add("grant_type", "password");
        form.add("client_id", "admin-cli");
        form.add("username", "admin");
        form.add("password", "admin");
        var client = RestClient.builder().baseUrl(keycloakUrl).build();
        var token = client.post().uri("/realms/master/protocol/openid-connect/token")
                .contentType(MediaType.APPLICATION_FORM_URLENCODED).body(form).retrieve().body(Map.class);
        var users = client.get().uri("/admin/realms/esp/users?username={u}&exact=true", username)
                .headers(h -> h.setBearerAuth((String) token.get("access_token"))).retrieve()
                .body(java.util.List.class);
        return (String) ((Map<?, ?>) users.getFirst()).get("id");
    }
}
