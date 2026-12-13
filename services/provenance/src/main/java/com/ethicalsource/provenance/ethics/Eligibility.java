package com.ethicalsource.provenance.ethics;

import java.util.List;

/** Provenance's view of supplier's eligibility answer; certificates are deliberately not read. */
public record Eligibility(String supplierId, String material, boolean eligible, String status, List<String> reasons) {

    public Eligibility {
        reasons = reasons == null ? List.of() : List.copyOf(reasons);
    }
}
