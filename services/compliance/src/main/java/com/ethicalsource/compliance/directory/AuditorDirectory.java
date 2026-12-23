package com.ethicalsource.compliance.directory;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.security.oauth2.core.OAuth2AuthorizationException;
import org.springframework.stereotype.Service;
import org.springframework.web.client.RestClientException;

/** Users holding the realm role `auditor`, cached for five minutes and served stale for an hour if Keycloak fails. */
@Service
public class AuditorDirectory {

    private static final Logger log = LoggerFactory.getLogger(AuditorDirectory.class);
    private static final String ROLE = "auditor";
    private static final int PAGE_SIZE = 100;
    private static final Duration TTL = Duration.ofMinutes(5);
    private static final Duration MAX_STALE = Duration.ofHours(1);

    private record Snapshot(List<Auditor> auditors, Instant loadedAt) {}

    private final KeycloakAdminClient client;
    private final KeycloakProperties props;
    private final Clock clock;
    private volatile Snapshot snapshot;

    AuditorDirectory(KeycloakAdminClient client, KeycloakProperties props, Clock clock) {
        this.client = client;
        this.props = props;
        this.clock = clock;
    }

    public List<Auditor> list() {
        var current = snapshot;
        if (current != null && youngerThan(current, TTL)) {
            return current.auditors();
        }
        try {
            return refresh();
        } catch (DirectoryUnavailableException e) {
            if (current == null || !youngerThan(current, MAX_STALE)) {
                throw e;
            }
            log.warn("Serving the auditor list loaded at {}", current.loadedAt());
            return current.auditors();
        }
    }

    /** Returns the auditor, refreshing once on a miss so a just-created auditor is not rejected. */
    public Auditor require(String userId) {
        return find(list(), userId).or(() -> find(refresh(), userId)).orElseThrow(() -> new NotAnAuditorException(userId));
    }

    void invalidate() {
        snapshot = null;
    }

    private boolean youngerThan(Snapshot loaded, Duration age) {
        return loaded.loadedAt().plus(age).isAfter(clock.instant());
    }

    private static Optional<Auditor> find(List<Auditor> auditors, String userId) {
        return auditors.stream().filter(a -> a.id().equals(userId)).findFirst();
    }

    private synchronized List<Auditor> refresh() {
        try {
            var all = new ArrayList<Auditor>();
            List<KeycloakAdminClient.KeycloakUser> page;
            var first = 0;
            do {
                page = client.usersWithRole(props.realm(), ROLE, first, PAGE_SIZE);
                page.stream().filter(KeycloakAdminClient.KeycloakUser::enabled).map(AuditorDirectory::toAuditor).forEach(all::add);
                first += PAGE_SIZE;
            } while (page.size() == PAGE_SIZE);
            var loaded = List.copyOf(all);
            snapshot = new Snapshot(loaded, clock.instant());
            return loaded;
        } catch (RestClientException | OAuth2AuthorizationException e) {
            // Keep the cause visible: a 401/403 (secret or role) must be distinguishable from an outage.
            log.warn("Keycloak auditor lookup failed", e);
            throw new DirectoryUnavailableException(e);
        }
    }

    private static Auditor toAuditor(KeycloakAdminClient.KeycloakUser user) {
        var name = ((user.firstName() == null ? "" : user.firstName()) + " "
                + (user.lastName() == null ? "" : user.lastName())).strip();
        return new Auditor(user.id(), user.username(), name.isEmpty() ? user.username() : name);
    }
}
