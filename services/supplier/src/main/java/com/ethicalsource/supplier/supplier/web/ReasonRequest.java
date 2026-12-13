package com.ethicalsource.supplier.supplier.web;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

// 500 matches the banned_reason column.
public record ReasonRequest(@NotBlank @Size(min = 1, max = 500) String reason) {}
