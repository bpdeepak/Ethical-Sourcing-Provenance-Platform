package com.ethicalsource.supplier.eligibility;

import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

/** Whether a supplier may back a ledger write for a material; the shape provenance depends on. */
public record Eligibility(String supplierId, String material, boolean eligible, String status,
        List<String> reasons, List<CertificateRef> certificates, Instant checkedAt) {

    public record CertificateRef(UUID id, String standard, LocalDate validTo) {}
}
