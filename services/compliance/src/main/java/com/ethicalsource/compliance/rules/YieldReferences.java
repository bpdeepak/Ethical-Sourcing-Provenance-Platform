package com.ethicalsource.compliance.rules;

import java.math.BigDecimal;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/** Lookup of reference yields by material pair and normalised units. */
public final class YieldReferences {

    private record Key(String inputMaterial, String outputMaterial, String inputUnit, String outputUnit) {}

    private final Map<Key, BigDecimal> maxYields;

    private YieldReferences(Map<Key, BigDecimal> maxYields) {
        this.maxYields = maxYields;
    }

    public static YieldReferences of(List<YieldReference> rows) {
        var map = new HashMap<Key, BigDecimal>();
        for (var r : rows) {
            map.put(new Key(r.inputMaterial(), r.outputMaterial(), r.inputUnit(), r.outputUnit()), r.maxYield());
        }
        return new YieldReferences(Map.copyOf(map));
    }

    public Optional<BigDecimal> maxYield(String inputMaterial, String outputMaterial, String inputUnit,
            String outputUnit) {
        return Optional.ofNullable(maxYields.get(new Key(inputMaterial, outputMaterial, inputUnit, outputUnit)));
    }
}
