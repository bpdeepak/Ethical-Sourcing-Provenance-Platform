package com.ethicalsource.supplier.certificate.web;

import com.ethicalsource.supplier.certificate.Certificate;
import com.ethicalsource.supplier.certificate.CertificateStandard;
import com.ethicalsource.supplier.certificate.CertificateStatus;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;
import org.jspecify.annotations.Nullable;

public record CertificateResponse(UUID id, String supplierId, CertificateStandard standard,
        String certificateNumber, String issuer, List<String> materials, LocalDate validFrom, LocalDate validTo,
        CertificateStatus status, @Nullable String rejectionReason, String submittedBy,
        @Nullable String verifiedBy,
        Instant createdAt) {

    static CertificateResponse of(Certificate c) {
        return new CertificateResponse(c.getId(), c.getSupplierId(), c.getStandard(), c.getCertificateNumber(),
                c.getIssuer(), c.getMaterials(), c.getValidFrom(), c.getValidTo(), c.getStatus(),
                c.getRejectionReason(), c.getSubmittedBy(), c.getVerifiedBy(), c.getCreatedAt());
    }
}
