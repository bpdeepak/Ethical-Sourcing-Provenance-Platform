package com.ethicalsource.supplier.supplier.web;

import com.ethicalsource.supplier.supplier.Supplier;
import com.ethicalsource.supplier.supplier.SupplierStatus;
import java.util.Comparator;
import java.util.List;
import org.jspecify.annotations.Nullable;

public record SupplierResponse(String id, String name, String country, String contactEmail,
        SupplierStatus status, int trustScore, @Nullable String bannedReason, List<SiteResponse> sites, Long version) {

    static SupplierResponse of(Supplier s) {
        var sites = s.getSites().stream()
                .sorted(Comparator.comparing(site -> site.getName()))
                .map(SiteResponse::of).toList();
        return new SupplierResponse(s.getId(), s.getName(), s.getCountry(), s.getContactEmail(), s.getStatus(),
                s.getTrustScore(), s.getBannedReason(), sites, s.getVersion());
    }
}
