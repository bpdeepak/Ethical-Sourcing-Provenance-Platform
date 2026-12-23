package com.ethicalsource.notification.directory;

import com.ethicalsource.notification.directory.KeycloakUsersClient.KeycloakUser;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Collection;
import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.security.oauth2.core.OAuth2AuthorizationException;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClientException;

/** Display names for user ids, as far as Keycloak can give them. */
@Component
public class UserNames {

    private static final Logger log = LoggerFactory.getLogger(UserNames.class);
    private static final Duration TTL = Duration.ofMinutes(10);
    private static final String SYSTEM = "system";

    // A null name is a deleted user
    private record Cached(@Nullable String name, Instant expiresAt) {}

    private final KeycloakUsersClient client;
    private final String realm;
    private final Clock clock;
    // shortcut: never evicted, one entry per person seen; bound it if users reach the many thousands
    private final Map<String, Cached> cache = new ConcurrentHashMap<>();

    UserNames(KeycloakUsersClient client, KeycloakProperties props, Clock clock) {
        this.client = client;
        this.realm = props.realm();
        this.clock = clock;
    }

    /** Holds only the ids that have a name; ids that could not be looked up are left out. */
    public Map<String, String> of(Collection<String> userIds) {
        var names = new HashMap<String, String>();
        var now = clock.instant();
        var unavailable = false;
        for (var id : userIds.stream().distinct().filter(id -> !SYSTEM.equals(id)).toList()) {
            var cached = cache.get(id);
            if (cached == null || !cached.expiresAt().isAfter(now)) {
                // After one failure the rest of the page would only wait for the same timeout
                if (unavailable) {
                    continue;
                }
                try {
                    cached = new Cached(lookUp(id), now.plus(TTL));
                    cache.put(id, cached);
                } catch (RestClientException | OAuth2AuthorizationException e) {
                    log.warn("Keycloak name lookup failed", e);
                    unavailable = true;
                    continue;
                }
            }
            if (cached.name() != null) {
                names.put(id, cached.name());
            }
        }
        return names;
    }

    private @Nullable String lookUp(String userId) {
        return RecipientDirectory.byId(client, realm, userId).stream()
                .findFirst().map(UserNames::displayName).orElse(null);
    }

    private static String displayName(KeycloakUser user) {
        var name = ((user.firstName() == null ? "" : user.firstName()) + " "
                + (user.lastName() == null ? "" : user.lastName())).strip();
        return name.isEmpty() ? user.username() : name;
    }
}
