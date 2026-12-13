package com.ethicalsource.supplier.supplier.web;

import com.ethicalsource.supplier.supplier.Site;
import com.ethicalsource.supplier.supplier.SiteKind;
import java.math.BigDecimal;
import java.util.UUID;

public record SiteResponse(UUID id, String name, SiteKind kind, BigDecimal latitude, BigDecimal longitude) {

    static SiteResponse of(Site s) {
        return new SiteResponse(s.getId(), s.getName(), s.getKind(), s.getLatitude(), s.getLongitude());
    }
}
