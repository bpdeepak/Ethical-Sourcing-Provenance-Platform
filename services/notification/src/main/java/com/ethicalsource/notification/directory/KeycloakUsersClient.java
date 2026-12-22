package com.ethicalsource.notification.directory;

import java.util.List;
import java.util.Map;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.service.annotation.GetExchange;
import org.springframework.web.service.annotation.HttpExchange;

/** The slice of the Keycloak Admin REST API that finds recipients. */
@HttpExchange
interface KeycloakUsersClient {

    @GetExchange("/admin/realms/{realm}/roles/{role}/users")
    List<KeycloakUser> usersWithRole(@PathVariable("realm") String realm, @PathVariable("role") String role,
            @RequestParam("first") int first, @RequestParam("max") int max);

    // briefRepresentation=false, so the attributes come back to be compared
    @GetExchange("/admin/realms/{realm}/users?enabled=true&exact=true&briefRepresentation=false")
    List<KeycloakUser> usersByAttribute(@PathVariable("realm") String realm, @RequestParam("q") String query,
            @RequestParam("first") int first, @RequestParam("max") int max);

    @GetExchange("/admin/realms/{realm}/users/{id}")
    KeycloakUser user(@PathVariable("realm") String realm, @PathVariable("id") String id);

    record KeycloakUser(String id, boolean enabled, boolean emailVerified, String email,
            Map<String, List<String>> attributes) {}
}
