package com.ethicalsource.compliance.audits.web;

import com.ethicalsource.compliance.audits.AuditService.NewFinding;
import com.ethicalsource.compliance.audits.FindingCategory;
import com.ethicalsource.compliance.audits.FindingSeverity;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import org.jspecify.annotations.Nullable;

public record AddFindingRequest(@NotNull FindingCategory category, @NotNull FindingSeverity severity,
        @NotBlank String description, @Nullable String evidence) {

    NewFinding toFinding() {
        return new NewFinding(category, severity, description, evidence);
    }
}
