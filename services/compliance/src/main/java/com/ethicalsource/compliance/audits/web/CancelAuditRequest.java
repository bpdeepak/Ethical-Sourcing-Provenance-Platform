package com.ethicalsource.compliance.audits.web;

import jakarta.validation.constraints.NotBlank;

public record CancelAuditRequest(@NotBlank String reason) {}
