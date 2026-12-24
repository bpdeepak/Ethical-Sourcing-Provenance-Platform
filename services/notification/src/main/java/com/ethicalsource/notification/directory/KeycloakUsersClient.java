package com.ethicalsource.notification.directory;

import java.util.List;
import java.util.Map;
import org.jspecify.annotations.Nullable;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.service.annotation.GetExchange;
import org.springframework.web.service.annotation.HttpExchange;

/** The slice of the Keycloak Admin REST API that finds recipients and names. */
@HttpExchange
interface KeycloakUsersClient {

    // briefRepresentation=false, so the attributes come back to be compared
    @GetExchange("/admin/realms/{realm}/roles/{role}/users?briefRepresentation=false")
    List<KeycloakUser> usersWithRole(@PathVariable("realm") String realm, @PathVariable("role") String role,
            @RequestParam("first") int first, @RequestParam("max") int max);

    @GetExchange("/admin/realms/{realm}/users/{id}")
    KeycloakUser user(@PathVariable("realm") String realm, @PathVariable("id") String id);

    record KeycloakUser(String id, boolean enabled, boolean emailVerified, String email,
            Map<String, List<String>> attributes, String username, @Nullable String firstName,
            @Nullable String lastName) {}
}
