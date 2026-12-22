package com.ethicalsource.compliance.rules.web;

import com.ethicalsource.compliance.rules.YieldReference;
import java.math.BigDecimal;

public record YieldResponse(String inputMaterial, String outputMaterial, String inputUnit, String outputUnit,
        BigDecimal minYield, BigDecimal maxYield) {

    static YieldResponse of(YieldReference r) {
        return new YieldResponse(r.inputMaterial(), r.outputMaterial(), r.inputUnit(), r.outputUnit(), r.minYield(),
                r.maxYield());
    }
}
