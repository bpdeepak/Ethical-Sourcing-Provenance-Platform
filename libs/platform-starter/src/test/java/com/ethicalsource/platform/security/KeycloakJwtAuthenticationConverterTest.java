package com.ethicalsource.platform.security;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.oauth2.jwt.Jwt;

class KeycloakJwtAuthenticationConverterTest {

    private final KeycloakJwtAuthenticationConverter converter = new KeycloakJwtAuthenticationConverter();

    private static Jwt jwt(Map<String, Object> claims) {
        return new Jwt("t", Instant.now(), Instant.now().plusSeconds(60), Map.of("alg", "RS256"), claims);
    }

    @Test
    void mapsKnownRealmRolesAndIgnoresOthers() {
        var jwt = jwt(Map.of("sub", "u-1",
                "realm_access", Map.of("roles", List.of("supplier", "offline_access", "default-roles-esp")),
                "supplier_id", "SUP-001"));

        var auth = converter.convert(jwt);

        assertThat(auth.getAuthorities()).extracting(GrantedAuthority::getAuthority).containsExactly("ROLE_SUPPLIER");
        assertThat(auth.getName()).isEqualTo("u-1");
    }

    @Test
    void officerWithoutSupplierClaimHasNullSupplierId() {
        var user = CurrentUser.from(jwt(Map.of("sub", "u-2", "realm_access", Map.of("roles", List.of("officer")))));

        assertThat(user.supplierId()).isNull();
        assertThat(user.has(Role.OFFICER)).isTrue();
        assertThat(user.has(Role.AUDITOR)).isFalse();
    }

    @Test
    void missingRealmAccessMeansNoRoles() {
        var jwt = jwt(Map.of("sub", "u-3"));

        assertThat(converter.convert(jwt).getAuthorities()).isEmpty();
        assertThat(CurrentUser.from(jwt).roles()).isEmpty();
    }

    @Test
    void mapsServiceRole() {
        var jwt = jwt(Map.of("sub", "svc-1", "realm_access", Map.of("roles", List.of("service"))));

        assertThat(converter.convert(jwt).getAuthorities()).extracting(GrantedAuthority::getAuthority)
                .containsExactly("ROLE_SERVICE");
    }
}
