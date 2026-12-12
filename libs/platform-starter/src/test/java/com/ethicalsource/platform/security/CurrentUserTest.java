package com.ethicalsource.platform.security;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.ethicalsource.platform.web.ForbiddenException;
import java.util.Set;
import org.junit.jupiter.api.Test;

class CurrentUserTest {

    private static CurrentUser user(Role role, String supplierId) {
        return new CurrentUser("u-1", Set.of(role), supplierId);
    }

    @Test
    void officerPassesRequireAny() {
        assertThatCode(() -> user(Role.OFFICER, null).requireAny(Role.OFFICER)).doesNotThrowAnyException();
    }

    @Test
    void auditorFailsRequireAnyOfficer() {
        assertThatThrownBy(() -> user(Role.AUDITOR, null).requireAny(Role.OFFICER))
                .isInstanceOf(ForbiddenException.class);
    }

    @Test
    void serviceRoleIsRecognised() {
        assertThat(Role.fromClaim("service")).contains(Role.SERVICE);
        assertThatCode(() -> user(Role.SERVICE, null).requireAny(Role.OFFICER, Role.SERVICE))
                .doesNotThrowAnyException();
    }

    @Test
    void supplierPassesForOwnSupplierId() {
        assertThatCode(() -> user(Role.SUPPLIER, "SUP-001").requireSupplierOrAny("SUP-001", Role.OFFICER))
                .doesNotThrowAnyException();
    }

    @Test
    void supplierFailsForAnotherSupplier() {
        assertThatThrownBy(() -> user(Role.SUPPLIER, "SUP-001").requireSupplierOrAny("SUP-002", Role.OFFICER))
                .isInstanceOf(ForbiddenException.class);
    }

    @Test
    void supplierWithoutSupplierIdFails() {
        assertThatThrownBy(() -> user(Role.SUPPLIER, null).requireSupplierOrAny("SUP-001", Role.OFFICER))
                .isInstanceOf(ForbiddenException.class);
    }

    @Test
    void officerPassesSupplierOrAnyForAnySupplier() {
        assertThatCode(() -> user(Role.OFFICER, null).requireSupplierOrAny("SUP-002", Role.OFFICER))
                .doesNotThrowAnyException();
    }
}
