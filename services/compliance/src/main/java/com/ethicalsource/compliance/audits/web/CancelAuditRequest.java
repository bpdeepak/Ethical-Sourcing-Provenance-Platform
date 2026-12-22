package com.ethicalsource.compliance.audits.web;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public record CancelAuditRequest(@NotBlank @Size(min = 1, max = 500) String reason) {}
