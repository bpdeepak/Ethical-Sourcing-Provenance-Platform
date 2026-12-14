package com.ethicalsource.compliance.audits.web;

import com.ethicalsource.compliance.audits.Outcome;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;

public record CloseAuditRequest(@NotNull Outcome outcome, @NotBlank String summary) {}
