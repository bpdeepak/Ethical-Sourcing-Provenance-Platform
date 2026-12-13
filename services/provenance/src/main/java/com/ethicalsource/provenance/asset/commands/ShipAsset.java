package com.ethicalsource.provenance.asset.commands;

import com.ethicalsource.provenance.ethics.EthicalSubject;
import java.util.Set;
import java.util.UUID;

public record ShipAsset(UUID requestId, String actorSupplierId, String actorUser, UUID assetId, String material,
        String to, UUID siteId) implements EthicalSubject {

    @Override
    public Set<String> materials() {
        return Set.of(material);
    }

    @Override
    public String recipientSupplierId() {
        return to;
    }
}
