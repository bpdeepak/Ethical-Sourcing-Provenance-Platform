package com.ethicalsource.provenance.asset.web;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import java.math.BigDecimal;
import java.util.UUID;

public record CreateAssetRequest(@NotNull UUID requestId, @NotBlank String material, @NotNull @Positive BigDecimal quantity,
        @NotBlank String unit, @NotNull UUID siteId) {}
