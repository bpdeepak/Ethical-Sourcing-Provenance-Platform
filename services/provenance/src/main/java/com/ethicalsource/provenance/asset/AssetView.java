package com.ethicalsource.provenance.asset;

import com.ethicalsource.provenance.ledger.AssetRole;
import java.math.BigDecimal;
import java.util.UUID;
import org.jspecify.annotations.Nullable;

/** An asset as the write that touched it left it. */
public record AssetView(UUID id, AssetRole role, String material, BigDecimal quantity, String unit,
        AssetStatus status, @Nullable String holderSupplierId, @Nullable String consignedTo) {

    static AssetView of(Asset a, AssetRole role) {
        return new AssetView(a.getId(), role, a.getMaterial(), a.getQuantity(), a.getUnit().code(), a.getStatus(),
                a.getHolderSupplierId(), a.getConsignedTo());
    }
}
