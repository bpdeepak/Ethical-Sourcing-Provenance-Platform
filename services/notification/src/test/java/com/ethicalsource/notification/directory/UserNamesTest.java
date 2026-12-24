package com.ethicalsource.notification.directory;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.ethicalsource.notification.directory.KeycloakUsersClient.KeycloakUser;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.security.oauth2.core.OAuth2AuthorizationException;
import org.springframework.security.oauth2.core.OAuth2Error;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.ResourceAccessException;

class UserNamesTest {

    private final KeycloakUsersClient client = mock(KeycloakUsersClient.class);
    private final Clock clock = mock(Clock.class);
    private final UserNames names = new UserNames(client,
            new KeycloakProperties("http://kc", "esp", Duration.ZERO, Duration.ZERO), clock);
    private Instant now = Instant.parse("2026-12-23T10:00:00Z");

    @BeforeEach
    void startClock() {
        when(clock.instant()).thenAnswer(call -> now);
    }

    @Test
    void listsIdsWhenKeycloakIsDown() {
        when(client.user("esp", "a")).thenThrow(new ResourceAccessException("down"));

        assertThat(names.of(List.of("a", "b", "c"))).isEmpty();

        verify(client, times(1)).user(anyString(), anyString());
    }

    @Test
    void namesAlreadyKnownSurviveAnOutageAndOutagesAreNotRemembered() {
        when(client.user("esp", "a")).thenReturn(user("a", "Ada", "Lovelace"));
        when(client.user("esp", "b"))
                .thenThrow(new OAuth2AuthorizationException(new OAuth2Error("invalid_client")))
                .thenReturn(user("b", "Bob", "Stone"));
        names.of(List.of("a"));

        assertThat(names.of(List.of("b", "a"))).isEqualTo(Map.of("a", "Ada Lovelace"));
        assertThat(names.of(List.of("b"))).isEqualTo(Map.of("b", "Bob Stone"));
    }

    @Test
    void remembersANameForTenMinutes() {
        when(client.user("esp", "a")).thenReturn(user("a", "Ada", "Lovelace"));
        names.of(List.of("a", "a"));

        now = now.plus(Duration.ofMinutes(10)).minusSeconds(1);
        assertThat(names.of(List.of("a"))).containsEntry("a", "Ada Lovelace");
        verify(client, times(1)).user("esp", "a");

        now = now.plusSeconds(1);
        names.of(List.of("a"));
        verify(client, times(2)).user("esp", "a");
    }

    @Test
    void usesTheUsernameWhenThereIsNoName() {
        when(client.user("esp", "a")).thenReturn(user("a", null, null));
        when(client.user("esp", "b")).thenReturn(user("b", null, "Stone"));

        assertThat(names.of(List.of("a", "b"))).isEqualTo(Map.of("a", "a@demo.esp", "b", "Stone"));
    }

    @Test
    void remembersADeletedUser() {
        when(client.user("esp", "gone")).thenThrow(notFound("{\"error\":\"User not found\"}"));

        assertThat(names.of(List.of("gone"))).isEmpty();
        assertThat(names.of(List.of("gone"))).isEmpty();

        verify(client, times(1)).user("esp", "gone");
    }

    @Test
    void aWrongRealmIsAnOutageNotADeletedUser() {
        when(client.user("esp", "a")).thenThrow(notFound("{\"error\":\"Realm not found.\"}"));

        assertThat(names.of(List.of("a"))).isEmpty();
        names.of(List.of("a"));

        verify(client, times(2)).user("esp", "a");
    }

    @Test
    void neverLooksUpTheSystem() {
        assertThat(names.of(List.of("system"))).isEmpty();

        verifyNoInteractions(client);
    }

    private static KeycloakUser user(String id, String first, String last) {
        return new KeycloakUser(id, true, true, null, null, id + "@demo.esp", first, last);
    }

    private static HttpClientErrorException notFound(String body) {
        return HttpClientErrorException.create(HttpStatus.NOT_FOUND, "Not Found", HttpHeaders.EMPTY,
                body.getBytes(StandardCharsets.UTF_8), StandardCharsets.UTF_8);
    }
}
