package com.ethicalsource.provenance.asset.web;

import jakarta.validation.constraints.NotNull;
import java.util.UUID;

public record ReceiveRequest(@NotNull UUID requestId, @NotNull UUID siteId) {}
