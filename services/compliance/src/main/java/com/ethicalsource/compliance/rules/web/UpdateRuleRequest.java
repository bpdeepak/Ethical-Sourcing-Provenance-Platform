package com.ethicalsource.compliance.rules.web;

import com.ethicalsource.compliance.rules.Severity;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.util.Map;

public record UpdateRuleRequest(@NotBlank @Size(max = 120) String name, @NotNull Severity severity,
        @NotNull Map<String, Object> params, @NotNull Boolean enabled, @NotNull Long version) {}
