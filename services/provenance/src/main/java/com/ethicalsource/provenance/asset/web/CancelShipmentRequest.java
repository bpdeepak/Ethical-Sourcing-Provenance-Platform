package com.ethicalsource.provenance.asset.web;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.util.UUID;

public record CancelShipmentRequest(@NotNull UUID requestId, @NotBlank @Size(max = 500) String reason) {}
