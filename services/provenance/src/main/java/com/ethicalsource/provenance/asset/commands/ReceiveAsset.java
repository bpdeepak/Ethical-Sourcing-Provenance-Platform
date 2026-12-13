package com.ethicalsource.provenance.asset.commands;

import com.ethicalsource.provenance.ethics.EthicalSubject;
import java.util.Set;
import java.util.UUID;

public record ReceiveAsset(UUID requestId, String actorSupplierId, String actorUser, UUID assetId, String material,
        UUID siteId) implements EthicalSubject {

    @Override
    public Set<String> materials() {
        return Set.of(material);
    }
}
