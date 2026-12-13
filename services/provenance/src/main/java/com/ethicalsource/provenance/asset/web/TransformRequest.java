package com.ethicalsource.provenance.asset.web;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;
import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;

public record TransformRequest(@NotNull UUID requestId, @NotNull UUID siteId,
        @NotEmpty @Size(max = 20) List<@NotNull UUID> inputs,
        @NotEmpty @Size(max = 20) List<@NotNull @Valid Output> outputs) {

    public record Output(@NotBlank String material, @NotNull @Positive BigDecimal quantity, @NotBlank String unit) {}
}
