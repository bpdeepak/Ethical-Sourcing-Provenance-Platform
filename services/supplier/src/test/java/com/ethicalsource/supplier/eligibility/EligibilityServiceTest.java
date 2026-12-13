package com.ethicalsource.supplier.eligibility;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.ethicalsource.platform.security.CurrentUser;
import com.ethicalsource.platform.security.Role;
import com.ethicalsource.platform.web.ForbiddenException;
import com.ethicalsource.platform.web.NotFoundException;
import com.ethicalsource.supplier.certificate.Certificate;
import com.ethicalsource.supplier.certificate.CertificateRepository;
import com.ethicalsource.supplier.certificate.CertificateStandard;
import com.ethicalsource.supplier.certificate.CertificateStatus;
import com.ethicalsource.supplier.supplier.SiteKind;
import com.ethicalsource.supplier.supplier.Supplier;
import com.ethicalsource.supplier.supplier.SupplierRepository;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class EligibilityServiceTest {

    private static final LocalDate TODAY = LocalDate.of(2026, 12, 13);
    private static final Clock CLOCK = Clock.fixed(Instant.parse("2026-12-13T10:15:30Z"), ZoneOffset.UTC);
    private static final CurrentUser SERVICE = new CurrentUser("svc", Set.of(Role.SERVICE), null);

    private final SupplierRepository suppliers = mock(SupplierRepository.class);
    private final CertificateRepository certificates = mock(CertificateRepository.class);
    private final EligibilityService service = new EligibilityService(suppliers, certificates, CLOCK);

    private Supplier supplier(String state) {
        var s = Supplier.register("SUP-001", "Acme", "IN", "a@acme.example");
        switch (state) {
            case "APPROVED" -> s.approve();
            case "REJECTED" -> s.reject("bad");
            case "BANNED" -> {
                s.approve();
                s.ban("fraud", false);
            }
            default -> { }
        }
        when(suppliers.findById("SUP-001")).thenReturn(Optional.of(s));
        return s;
    }

    private void verifiedCert(String material, LocalDate validTo) {
        var c = Certificate.submit("SUP-001", CertificateStandard.GOTS, "G-1", "CU", List.of(material),
                TODAY.minusYears(1), validTo, "sup");
        c.verify("off", TODAY.minusDays(30));
        when(certificates.findBySupplierIdAndStatus("SUP-001", CertificateStatus.VERIFIED)).thenReturn(List.of(c));
    }

    @Test
    void approvedWithValidCertificateIsEligible() {
        supplier("APPROVED");
        verifiedCert("COTTON", TODAY);

        var result = service.check(SERVICE, "SUP-001", "COTTON", null);

        assertThat(result.eligible()).isTrue();
        assertThat(result.reasons()).isEmpty();
        assertThat(result.status()).isEqualTo("APPROVED");
        assertThat(result.certificates()).singleElement().satisfies(c -> {
            assertThat(c.standard()).isEqualTo("GOTS");
            assertThat(c.validTo()).isEqualTo(TODAY);
        });
        assertThat(result.checkedAt()).isEqualTo(CLOCK.instant());
    }

    @Test
    void expiredCertificateGivesNoValidCertificateReason() {
        supplier("APPROVED");
        verifiedCert("COTTON", TODAY.minusDays(1));

        var result = service.check(SERVICE, "SUP-001", "COTTON", null);

        assertThat(result.eligible()).isFalse();
        assertThat(result.reasons()).containsExactly("NO_VALID_CERTIFICATE_FOR_MATERIAL");
        assertThat(result.certificates()).isEmpty();
    }

    @Test
    void certificateForAnotherMaterialDoesNotCount() {
        supplier("APPROVED");
        verifiedCert("WOOL", TODAY.plusDays(5));

        assertThat(service.check(SERVICE, "SUP-001", "COTTON", null).reasons())
                .containsExactly("NO_VALID_CERTIFICATE_FOR_MATERIAL");
    }

    @Test
    void bannedListsStatusReasonBeforeCertificateReason() {
        supplier("BANNED");

        assertThat(service.check(SERVICE, "SUP-001", "COTTON", null).reasons())
                .containsExactly("SUPPLIER_BANNED", "NO_VALID_CERTIFICATE_FOR_MATERIAL");
    }

    @Test
    void bannedWithValidCertificateHasOnlyTheBanReason() {
        supplier("BANNED");
        verifiedCert("COTTON", TODAY.plusDays(5));

        assertThat(service.check(SERVICE, "SUP-001", "COTTON", null).reasons()).containsExactly("SUPPLIER_BANNED");
    }

    @Test
    void pendingAndRejectedAreNotApproved() {
        supplier("PENDING");
        verifiedCert("COTTON", TODAY.plusDays(5));
        assertThat(service.check(SERVICE, "SUP-001", "COTTON", null).reasons())
                .containsExactly("SUPPLIER_NOT_APPROVED");

        supplier("REJECTED");
        assertThat(service.check(SERVICE, "SUP-001", "COTTON", null).reasons())
                .containsExactly("SUPPLIER_NOT_APPROVED");
    }

    @Test
    void materialIsNormalisedToUpperCase() {
        supplier("APPROVED");
        verifiedCert("COTTON", TODAY);

        var result = service.check(SERVICE, "SUP-001", " cotton ", null);

        assertThat(result.material()).isEqualTo("COTTON");
        assertThat(result.eligible()).isTrue();
    }

    @Test
    void blankOrMalformedMaterialIsRejected() {
        supplier("APPROVED");
        for (String bad : new String[] {null, "", "  ", "c", "1COTTON", "COT-TON", "A".repeat(33)}) {
            assertThatThrownBy(() -> service.check(SERVICE, "SUP-001", bad, null))
                    .isInstanceOf(InvalidMaterialException.class);
        }
    }

    @Test
    void unknownSupplierIsNotFound() {
        when(suppliers.findById("SUP-999")).thenReturn(Optional.empty());

        assertThatThrownBy(() -> service.check(SERVICE, "SUP-999", "COTTON", null))
                .isInstanceOf(NotFoundException.class);
    }

    @Test
    void supplierRoleIsForbidden() {
        var supplierUser = new CurrentUser("u", Set.of(Role.SUPPLIER), "SUP-001");

        assertThatThrownBy(() -> service.check(supplierUser, "SUP-001", "COTTON", null))
                .isInstanceOf(ForbiddenException.class);
    }

    @Test
    void ownSiteIsEligible() {
        var s = supplier("APPROVED");
        var site = s.addSite("Mill", SiteKind.FARM, BigDecimal.ONE, BigDecimal.ONE);
        verifiedCert("COTTON", TODAY);

        var result = service.check(SERVICE, "SUP-001", "COTTON", site.getId());

        assertThat(result.eligible()).isTrue();
        assertThat(result.reasons()).isEmpty();
    }

    @Test
    void foreignSiteGivesSiteNotOwned() {
        supplier("APPROVED");
        verifiedCert("COTTON", TODAY);

        var result = service.check(SERVICE, "SUP-001", "COTTON", UUID.randomUUID());

        assertThat(result.eligible()).isFalse();
        assertThat(result.reasons()).containsExactly("SITE_NOT_OWNED");
    }

    @Test
    void bannedWithForeignSiteListsBothReasons() {
        supplier("BANNED");
        verifiedCert("COTTON", TODAY.plusDays(5));

        assertThat(service.check(SERVICE, "SUP-001", "COTTON", UUID.randomUUID()).reasons())
                .containsExactly("SUPPLIER_BANNED", "SITE_NOT_OWNED");
    }
}
