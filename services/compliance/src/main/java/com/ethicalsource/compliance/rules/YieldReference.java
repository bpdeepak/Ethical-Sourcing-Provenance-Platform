package com.ethicalsource.compliance.rules;

import java.math.BigDecimal;

/** Output per unit of input for one material pair; units are the normalised ones. */
public record YieldReference(String inputMaterial, String outputMaterial, String inputUnit, String outputUnit,
        BigDecimal minYield, BigDecimal maxYield) {}
