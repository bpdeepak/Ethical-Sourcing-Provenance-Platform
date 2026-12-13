package com.ethicalsource.supplier.certificate.web;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

// 500 matches the rejection_reason column.
public record RejectCertificateRequest(@NotBlank @Size(max = 500) String reason) {}
