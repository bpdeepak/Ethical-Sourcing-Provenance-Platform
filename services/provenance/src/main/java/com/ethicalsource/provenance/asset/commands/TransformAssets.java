package com.ethicalsource.provenance.asset.commands;

import com.ethicalsource.provenance.asset.MeasureUnit;
import com.ethicalsource.provenance.ethics.EthicalSubject;
import java.math.BigDecimal;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

public record TransformAssets(UUID requestId, String actorSupplierId, String actorUser, UUID siteId,
        List<UUID> inputs, List<OutputSpec> outputs) implements EthicalSubject {

    public record OutputSpec(String material, BigDecimal quantity, MeasureUnit unit) {}

    @Override
    public Set<String> materials() {
        return outputs.stream().map(OutputSpec::material).collect(Collectors.toSet());
    }
}
