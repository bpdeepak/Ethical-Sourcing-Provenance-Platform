package com.ethicalsource.compliance.audits.web;

import com.ethicalsource.compliance.audits.Outcome;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

public record CloseAuditRequest(@NotNull Outcome outcome, @NotBlank @Size(min = 1, max = 2000) String summary) {}
