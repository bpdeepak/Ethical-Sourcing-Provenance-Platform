package com.ethicalsource.compliance.directory;

import java.util.List;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.service.annotation.GetExchange;
import org.springframework.web.service.annotation.HttpExchange;

/** The slice of the Keycloak Admin REST API the directory needs. */
@HttpExchange
interface KeycloakAdminClient {

    @GetExchange("/admin/realms/{realm}/roles/{role}/users")
    List<KeycloakUser> usersWithRole(@PathVariable("realm") String realm, @PathVariable("role") String role,
            @RequestParam("first") int first, @RequestParam("max") int max);

    record KeycloakUser(String id, String username, boolean enabled, String firstName, String lastName) {}
}
