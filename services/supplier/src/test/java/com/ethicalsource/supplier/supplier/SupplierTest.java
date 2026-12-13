package com.ethicalsource.supplier.supplier;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.ethicalsource.platform.web.ConflictException;
import com.ethicalsource.supplier.supplier.events.SupplierApproved;
import com.ethicalsource.supplier.supplier.events.SupplierBanned;
import com.ethicalsource.supplier.supplier.events.SupplierRegistered;
import com.ethicalsource.supplier.supplier.events.SupplierReinstated;
import com.ethicalsource.supplier.supplier.events.SupplierRejected;
import java.math.BigDecimal;
import java.util.List;
import org.junit.jupiter.api.Test;

class SupplierTest {

    private Supplier pending() {
        return Supplier.register("SUP-001", "Acme Cotton", "IN", "ops@acme.example");
    }

    private Supplier approved() {
        Supplier s = pending();
        s.approve();
        s.clearDomainEvents();
        return s;
    }

    private Supplier banned() {
        Supplier s = approved();
        s.ban("fraud", false);
        s.clearDomainEvents();
        return s;
    }

    @Test
    void registerStartsPendingWithScore70AndEmitsOneEvent() {
        Supplier s = pending();

        assertThat(s.getStatus()).isEqualTo(SupplierStatus.PENDING);
        assertThat(s.getTrustScore()).isEqualTo(70);
        assertThat(s.getVersion()).isNull();
        assertThat(s.domainEvents()).singleElement().isInstanceOfSatisfying(SupplierRegistered.class, e -> {
            assertThat(e.supplierId()).isEqualTo("SUP-001");
            assertThat(e.name()).isEqualTo("Acme Cotton");
            assertThat(e.country()).isEqualTo("IN");
            assertThat(e.eventId()).isNotNull();
            assertThat(e.occurredAt()).isNotNull();
        });
    }

    @Test
    void approvingTwiceConflictsAndEmitsNoSecondEvent() {
        Supplier s = pending();
        s.approve();

        assertThatThrownBy(s::approve)
                .isInstanceOf(ConflictException.class)
                .hasMessageContaining("APPROVED");

        assertThat(s.domainEvents()).filteredOn(SupplierApproved.class::isInstance).hasSize(1);
    }

    @Test
    void rejectMovesPendingToRejected() {
        Supplier s = pending();
        s.reject("no audit");

        assertThat(s.getStatus()).isEqualTo(SupplierStatus.REJECTED);
        assertThat(s.domainEvents()).last().isEqualTo(
                new SupplierRejected(eventIdOfLast(s), occurredAtOfLast(s), "SUP-001", "no audit"));
    }

    @Test
    void banningAPendingSupplierConflicts() {
        Supplier s = pending();

        assertThatThrownBy(() -> s.ban("x", false)).isInstanceOf(ConflictException.class);
        assertThat(s.getStatus()).isEqualTo(SupplierStatus.PENDING);
    }

    @Test
    void banRecordsReasonAndAutomaticFlag() {
        Supplier s = approved();
        s.ban("score below 40", true);

        assertThat(s.getStatus()).isEqualTo(SupplierStatus.BANNED);
        assertThat(s.getBannedReason()).isEqualTo("score below 40");
        assertThat(s.domainEvents()).singleElement().isInstanceOfSatisfying(SupplierBanned.class, e -> {
            assertThat(e.automatic()).isTrue();
            assertThat(e.reason()).isEqualTo("score below 40");
        });
    }

    @Test
    void reinstatingABannedSupplierApprovesItAndEmitsEvent() {
        Supplier s = banned();
        s.reinstate("appeal upheld");

        assertThat(s.getStatus()).isEqualTo(SupplierStatus.APPROVED);
        assertThat(s.getBannedReason()).isNull();
        assertThat(s.domainEvents()).singleElement().isInstanceOf(SupplierReinstated.class);
    }

    @Test
    void reinstatingANonBannedSupplierConflicts() {
        Supplier s = approved();

        assertThatThrownBy(() -> s.reinstate("x")).isInstanceOf(ConflictException.class);
        assertThat(s.domainEvents()).isEmpty();
    }

    @Test
    void rejectedSupplierCannotBeApproved() {
        Supplier s = pending();
        s.reject("no");

        assertThatThrownBy(s::approve).isInstanceOf(ConflictException.class);
    }

    @Test
    void addSiteRejectsOutOfRangeLatitude() {
        Supplier s = pending();

        assertThatThrownBy(() -> s.addSite("Farm", SiteKind.FARM, new BigDecimal("91"), BigDecimal.ZERO))
                .isInstanceOf(IllegalArgumentException.class);
        assertThat(s.getSites()).isEmpty();
    }

    @Test
    void addSiteRejectsOutOfRangeLongitude() {
        Supplier s = pending();

        assertThatThrownBy(() -> s.addSite("Farm", SiteKind.FARM, BigDecimal.ZERO, new BigDecimal("180.1")))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void siteLifecycleAddUpdateRemove() {
        Supplier s = pending();
        Site site = s.addSite("Farm", SiteKind.FARM, new BigDecimal("12.5"), new BigDecimal("77.1"));
        s.updateSite(site.getId(), "Mill", SiteKind.MILL, new BigDecimal("13"), new BigDecimal("78"));

        assertThat(s.getSites()).singleElement().satisfies(x -> {
            assertThat(x.getName()).isEqualTo("Mill");
            assertThat(x.getKind()).isEqualTo(SiteKind.MILL);
        });

        s.removeSite(site.getId());
        assertThat(s.getSites()).isEmpty();
    }

    @Test
    void unknownSiteIsNotFound() {
        Supplier s = pending();

        assertThatThrownBy(() -> s.removeSite(java.util.UUID.randomUUID()))
                .isInstanceOf(com.ethicalsource.platform.web.NotFoundException.class);
    }

    @Test
    void updateProfileChangesNameAndEmail() {
        Supplier s = pending();
        s.updateProfile("New Name", "new@acme.example");

        assertThat(s.getName()).isEqualTo("New Name");
        assertThat(s.getContactEmail()).isEqualTo("new@acme.example");
    }

    private static java.util.UUID eventIdOfLast(Supplier s) {
        return ((SupplierRejected) List.copyOf(s.domainEvents()).getLast()).eventId();
    }

    private static java.time.Instant occurredAtOfLast(Supplier s) {
        return ((SupplierRejected) List.copyOf(s.domainEvents()).getLast()).occurredAt();
    }
}
