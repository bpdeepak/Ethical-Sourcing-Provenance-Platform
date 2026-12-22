package com.ethicalsource.compliance.audits.web;

import com.ethicalsource.compliance.audits.AuditQueries.AuditRow;
import com.ethicalsource.compliance.audits.AuditService.AuditView;
import com.ethicalsource.compliance.audits.AuditStatus;
import com.ethicalsource.compliance.audits.Finding;
import com.ethicalsource.compliance.audits.FindingCategory;
import com.ethicalsource.compliance.audits.FindingSeverity;
import com.ethicalsource.compliance.audits.Outcome;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;
import org.jspecify.annotations.Nullable;

public record AuditResponse(UUID id, String supplierId, @Nullable String supplierName, @Nullable String siteId,
        String standard, String scope, String auditorId, LocalDate dueDate, AuditStatus status,
        @Nullable Outcome outcome, @Nullable String summary, @Nullable List<FindingItem> findings, long version) {

    public record FindingItem(UUID id, FindingCategory category, FindingSeverity severity, String description,
            @Nullable String evidence, Instant recordedAt) {

        static FindingItem of(Finding f) {
            return new FindingItem(f.id(), f.category(), f.severity(), f.description(), f.evidence(), f.recordedAt());
        }
    }

    /** Lists leave findings out; fetch the audit for them. */
    static AuditResponse summary(AuditRow a) {
        return of(a, null);
    }

    static AuditResponse detail(AuditView view) {
        return of(view.audit(), view.findings() == null ? null
                : view.findings().stream().map(FindingItem::of).toList());
    }

    private static AuditResponse of(AuditRow a, @Nullable List<FindingItem> findings) {
        return new AuditResponse(a.id(), a.supplierId(), a.supplierName(), a.siteId(), a.standard(), a.scope(),
                a.auditorId(), a.dueDate(), a.status(), a.outcome(), a.summary(), findings, a.version());
    }
}
