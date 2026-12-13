package com.ethicalsource.supplier.supplier;

import static org.assertj.core.api.Assertions.assertThat;

import com.ethicalsource.supplier.supplier.events.SupplierBanned;
import com.ethicalsource.supplier.supplier.events.TrustScoreChanged;
import java.util.List;
import org.junit.jupiter.api.Test;

class SupplierTrustTest {

    private Supplier approvedAt(int score) {
        Supplier s = Supplier.register("SUP-001", "Acme Cotton", "IN", "ops@acme.example");
        s.approve();
        if (score != 70) {
            s.adjustTrust(score - 70, "setup", TrustCause.RULE_VIOLATED);
        }
        s.clearDomainEvents();
        return s;
    }

    @Test
    void dropFrom70To60RecordsOneEvent() {
        Supplier s = approvedAt(70);

        var result = s.adjustTrust(-10, "Certificate GOTS expired", TrustCause.CERTIFICATE_EXPIRED);

        assertThat(s.getTrustScore()).isEqualTo(60);
        assertThat(result.previousScore()).isEqualTo(70);
        assertThat(result.newScore()).isEqualTo(60);
        assertThat(result.delta()).isEqualTo(-10);
        assertThat(s.getStatus()).isEqualTo(SupplierStatus.APPROVED);
        assertThat(s.domainEvents()).singleElement().isInstanceOfSatisfying(TrustScoreChanged.class, e -> {
            assertThat(e.supplierId()).isEqualTo("SUP-001");
            assertThat(e.previousScore()).isEqualTo(70);
            assertThat(e.newScore()).isEqualTo(60);
            assertThat(e.reason()).isEqualTo("Certificate GOTS expired");
            assertThat(e.cause()).isEqualTo(TrustCause.CERTIFICATE_EXPIRED);
        });
    }

    @Test
    void droppingBelowFortyBansAutomaticallyAfterTheScoreEvent() {
        Supplier s = approvedAt(45);

        s.adjustTrust(-10, "expired", TrustCause.CERTIFICATE_EXPIRED);

        assertThat(s.getTrustScore()).isEqualTo(35);
        assertThat(s.getStatus()).isEqualTo(SupplierStatus.BANNED);
        var events = List.copyOf(s.domainEvents());
        assertThat(events).hasSize(2);
        assertThat(events.get(0)).isInstanceOf(TrustScoreChanged.class);
        assertThat(events.get(1)).isInstanceOfSatisfying(SupplierBanned.class, e -> {
            assertThat(e.automatic()).isTrue();
            assertThat(e.reason()).isNotBlank();
        });
    }

    @Test
    void exactlyFortyIsNotBanned() {
        Supplier s = approvedAt(50);

        s.adjustTrust(-10, "expired", TrustCause.CERTIFICATE_EXPIRED);

        assertThat(s.getTrustScore()).isEqualTo(40);
        assertThat(s.getStatus()).isEqualTo(SupplierStatus.APPROVED);
    }

    @Test
    void scoreClampsAtZero() {
        Supplier s = approvedAt(5);

        var result = s.adjustTrust(-10, "expired", TrustCause.CERTIFICATE_EXPIRED);

        assertThat(s.getTrustScore()).isZero();
        assertThat(result.delta()).isEqualTo(-5);
    }

    @Test
    void unchangedScoreIsANoOpWithoutEvents() {
        Supplier s = approvedAt(100);

        var result = s.adjustTrust(10, "bonus", TrustCause.AUDIT_CLOSED);

        assertThat(result.changed()).isFalse();
        assertThat(s.getTrustScore()).isEqualTo(100);
        assertThat(s.domainEvents()).isEmpty();
    }

    @Test
    void pendingSupplierBelowFortyIsNotBanned() {
        Supplier s = Supplier.register("SUP-002", "Pending Co", "IN", "p@acme.example");
        s.adjustTrust(-35, "violation", TrustCause.RULE_VIOLATED);
        s.clearDomainEvents();

        s.adjustTrust(-10, "expired", TrustCause.CERTIFICATE_EXPIRED);

        assertThat(s.getTrustScore()).isEqualTo(25);
        assertThat(s.getStatus()).isEqualTo(SupplierStatus.PENDING);
        assertThat(s.domainEvents()).singleElement().isInstanceOf(TrustScoreChanged.class);
    }
}
