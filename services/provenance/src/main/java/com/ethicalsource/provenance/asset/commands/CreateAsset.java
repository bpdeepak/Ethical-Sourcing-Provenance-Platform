package com.ethicalsource.provenance.asset.commands;

import com.ethicalsource.provenance.asset.MeasureUnit;
import com.ethicalsource.provenance.ethics.EthicalSubject;
import java.math.BigDecimal;
import java.util.Set;
import java.util.UUID;

public record CreateAsset(UUID requestId, String actorSupplierId, String actorUser, String material,
        BigDecimal quantity, MeasureUnit unit, UUID siteId) implements EthicalSubject {

    @Override
    public Set<String> materials() {
        return Set.of(material);
    }
}
