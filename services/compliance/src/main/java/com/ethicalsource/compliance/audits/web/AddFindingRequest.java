package com.ethicalsource.compliance.audits.web;

import com.ethicalsource.compliance.audits.AuditService.NewFinding;
import com.ethicalsource.compliance.audits.FindingCategory;
import com.ethicalsource.compliance.audits.FindingSeverity;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import org.jspecify.annotations.Nullable;

public record AddFindingRequest(@NotNull FindingCategory category, @NotNull FindingSeverity severity,
        @NotBlank @Size(min = 1, max = 2000) String description, @Nullable @Size(max = 2000) String evidence) {

    NewFinding toFinding() {
        return new NewFinding(category, severity, description, evidence);
    }
}
