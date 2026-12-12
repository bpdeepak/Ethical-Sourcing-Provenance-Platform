package com.ethicalsource.supplier.certificate;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.ethicalsource.platform.web.ConflictException;
import com.ethicalsource.supplier.certificate.events.CertificateExpired;
import com.ethicalsource.supplier.certificate.events.CertificateVerified;
import java.time.LocalDate;
import java.util.List;
import org.junit.jupiter.api.Test;

class CertificateTest {

    private static final LocalDate FROM = LocalDate.of(2026, 1, 1);
    private static final LocalDate TO = LocalDate.of(2026, 12, 31);

    private Certificate pending() {
        return Certificate.submit("SUP-001", CertificateStandard.GOTS, "G-1", "Control Union",
                List.of("cotton", "Cotton", "wool_blend"), FROM, TO, "user-1");
    }

    private Certificate verified() {
        var c = pending();
        c.verify("officer-1", FROM);
        return c;
    }

    @Test
    void materialsAreUpperCasedAndDeduplicated() {
        assertThat(pending().getMaterials()).containsExactly("COTTON", "WOOL_BLEND");
    }

    @Test
    void isValidOnIsInclusiveAtBothEndsOnceVerified() {
        var c = verified();

        assertThat(c.isValidOn(FROM)).isTrue();
        assertThat(c.isValidOn(TO)).isTrue();
        assertThat(c.isValidOn(FROM.minusDays(1))).isFalse();
        assertThat(c.isValidOn(TO.plusDays(1))).isFalse();
    }

    @Test
    void pendingCertificateIsNeverValid() {
        assertThat(pending().isValidOn(FROM)).isFalse();
    }

    @Test
    void verifyRecordsAnEventAndTheVerifier() {
        var c = pending();

        c.verify("officer-1", FROM);

        assertThat(c.getStatus()).isEqualTo(CertificateStatus.VERIFIED);
        assertThat(c.getVerifiedBy()).isEqualTo("officer-1");
        assertThat(c.domainEvents()).singleElement().isInstanceOfSatisfying(CertificateVerified.class, e -> {
            assertThat(e.supplierId()).isEqualTo("SUP-001");
            assertThat(e.materials()).containsExactly("COTTON", "WOOL_BLEND");
            assertThat(e.validTo()).isEqualTo(TO);
        });
    }

    @Test
    void verifyTwiceConflicts() {
        var c = verified();

        assertThatThrownBy(() -> c.verify("officer-1", FROM))
                .isInstanceOfSatisfying(ConflictException.class,
                        e -> assertThat(e.errorType()).isEqualTo("illegal-state-transition"));
    }

    @Test
    void verifyAfterValidToIsCertificateExpired() {
        var c = pending();

        assertThatThrownBy(() -> c.verify("officer-1", TO.plusDays(1)))
                .isInstanceOfSatisfying(ConflictException.class,
                        e -> assertThat(e.errorType()).isEqualTo("certificate-expired"));
    }

    @Test
    void verifyOnValidToItself() {
        var c = pending();

        c.verify("officer-1", TO);

        assertThat(c.getStatus()).isEqualTo(CertificateStatus.VERIFIED);
    }

    @Test
    void rejectOnlyFromPendingAndKeepsReason() {
        var c = pending();
        c.reject("blurry scan");

        assertThat(c.getStatus()).isEqualTo(CertificateStatus.REJECTED);
        assertThat(c.getRejectionReason()).isEqualTo("blurry scan");
        assertThatThrownBy(() -> c.reject("again")).isInstanceOf(ConflictException.class);
        assertThatThrownBy(() -> c.verify("o", FROM)).isInstanceOf(ConflictException.class);
    }

    @Test
    void expireOnlyFromVerifiedAndRecordsEvent() {
        var c = verified();
        c.clearDomainEvents();

        c.expire();

        assertThat(c.getStatus()).isEqualTo(CertificateStatus.EXPIRED);
        assertThat(c.domainEvents()).singleElement().isInstanceOf(CertificateExpired.class);
        assertThatThrownBy(() -> pending().expire()).isInstanceOf(ConflictException.class);
    }
}
