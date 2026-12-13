package com.ethicalsource.provenance.asset.web;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import java.util.UUID;

public record ShipRequest(@NotNull UUID requestId, @NotBlank String to, @NotNull UUID siteId) {}
