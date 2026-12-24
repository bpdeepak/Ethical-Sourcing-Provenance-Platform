package com.ethicalsource.notification.directory;

import com.ethicalsource.notification.directory.KeycloakUsersClient.KeycloakUser;
import com.ethicalsource.notification.inbox.Audience;
import java.util.ArrayList;
import java.util.List;
import java.util.function.BiFunction;
import org.springframework.stereotype.Component;
import org.springframework.web.client.HttpClientErrorException;

/** The people behind an audience who can be emailed. Lookup failures are thrown, never reported as nobody. */
@Component
public class RecipientDirectory {

    private static final int PAGE_SIZE = 100;

    private final KeycloakUsersClient client;
    private final String realm;

    RecipientDirectory(KeycloakUsersClient client, KeycloakProperties props) {
        this.client = client;
        this.realm = props.realm();
    }

    public List<Recipient> find(Audience audience) {
        List<KeycloakUser> users = switch (audience.type()) {
            case OFFICER -> allPages((first, max) -> client.usersWithRole(realm, "officer", first, max));
            // The inbox needs the role as well, and listing it takes fewer calls than a role check per match
            case SUPPLIER -> allPages((first, max) -> client.usersWithRole(realm, "supplier", first, max))
                    .stream().filter(u -> belongsTo(u, audience.key())).toList();
            case USER -> byId(client, realm, audience.key());
        };
        return users.stream()
                .filter(u -> u.enabled() && u.emailVerified() && u.email() != null && !u.email().isBlank())
                .map(u -> new Recipient(u.id(), u.email()))
                .toList();
    }

    private static boolean belongsTo(KeycloakUser user, String supplierId) {
        return user.attributes() != null
                && user.attributes().getOrDefault("supplier_id", List.of()).contains(supplierId);
    }

    /** The user, or nothing if Keycloak says there is no such user. */
    static List<KeycloakUser> byId(KeycloakUsersClient client, String realm, String userId) {
        try {
            return List.of(client.user(realm, userId));
        } catch (HttpClientErrorException.NotFound e) {
            // A wrong URL or realm is a 404 too, and must not read as a deleted user
            if (e.getResponseBodyAsString().contains("User not found")) {
                return List.of();
            }
            throw e;
        }
    }

    private static List<KeycloakUser> allPages(BiFunction<Integer, Integer, List<KeycloakUser>> fetch) {
        var all = new ArrayList<KeycloakUser>();
        List<KeycloakUser> page;
        var first = 0;
        do {
            page = fetch.apply(first, PAGE_SIZE);
            all.addAll(page);
            first += PAGE_SIZE;
        } while (page.size() == PAGE_SIZE);
        return all;
    }
}
