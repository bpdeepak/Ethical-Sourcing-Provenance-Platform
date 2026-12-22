package com.ethicalsource.platform.security;

import java.util.Arrays;
import java.util.Collection;
import java.util.EnumSet;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import com.ethicalsource.platform.web.ForbiddenException;
import org.jspecify.annotations.Nullable;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.jwt.Jwt;

/** The authenticated caller, derived from the access token. */
public record CurrentUser(String userId, Set<Role> roles, @Nullable String supplierId) {

    public CurrentUser {
        roles = Set.copyOf(roles);
    }

    public static CurrentUser from(Jwt jwt) {
        return new CurrentUser(jwt.getSubject(), rolesOf(jwt), jwt.getClaimAsString("supplier_id"));
    }

    /** The caller of the current request; empty for work no user started, such as a scheduled job. */
    public static Optional<CurrentUser> signedIn() {
        var auth = SecurityContextHolder.getContext().getAuthentication();
        return auth != null && auth.getPrincipal() instanceof Jwt jwt ? Optional.of(from(jwt)) : Optional.empty();
    }

    static Set<Role> rolesOf(Jwt jwt) {
        var roles = EnumSet.noneOf(Role.class);
        if (jwt.getClaim("realm_access") instanceof Map<?, ?> realmAccess
                && realmAccess.get("roles") instanceof Collection<?> names) {
            names.forEach(n -> Role.fromClaim(String.valueOf(n)).ifPresent(roles::add));
        }
        return roles;
    }

    public boolean has(Role role) {
        return roles.contains(role);
    }

    /** Passes if the user holds at least one of the roles. */
    public void requireAny(Role... allowed) {
        if (!hasAny(allowed)) {
            throw new ForbiddenException("Insufficient role for this operation");
        }
    }

    /** Passes for any of the roles, or for a supplier acting on its own supplier id. */
    public void requireSupplierOrAny(String ownerSupplierId, Role... allowed) {
        if (hasAny(allowed) || (has(Role.SUPPLIER) && ownerSupplierId.equals(supplierId))) {
            return;
        }
        throw new ForbiddenException("Not permitted to access this supplier");
    }

    private boolean hasAny(Role... allowed) {
        return Arrays.stream(allowed).anyMatch(this::has);
    }
}
