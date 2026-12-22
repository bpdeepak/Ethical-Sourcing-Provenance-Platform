package com.ethicalsource.compliance.alerts.web;

import com.ethicalsource.compliance.alerts.AlertQueries.AlertRow;
import com.ethicalsource.compliance.alerts.AlertService.AlertView;
import com.ethicalsource.compliance.alerts.AlertStatus;
import com.ethicalsource.compliance.rules.RuleTypeCode;
import com.ethicalsource.compliance.rules.Severity;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.jspecify.annotations.Nullable;

public record AlertResponse(UUID id, UUID ruleId, RuleTypeCode ruleType, String supplierId,
        @Nullable String supplierName, Severity severity, String title, AlertStatus status, @Nullable String note,
        Instant raisedAt, Instant updatedAt, @Nullable String updatedBy, long version,
        @Nullable List<ViolationItem> violations) {

    public record ViolationItem(UUID id, Instant occurredAt, Map<String, Object> evidence) {}

    static AlertResponse summary(AlertRow row) {
        return of(row, null);
    }

    static AlertResponse detail(AlertView view) {
        return of(view.alert(), view.violations().stream()
                .map(v -> new ViolationItem(v.id(), v.occurredAt(), v.evidence())).toList());
    }

    private static AlertResponse of(AlertRow a, @Nullable List<ViolationItem> violations) {
        return new AlertResponse(a.id(), a.ruleId(), a.ruleType(), a.supplierId(), a.supplierName(), a.severity(),
                a.title(), a.status(), a.note(), a.raisedAt(), a.updatedAt(), a.updatedBy(), a.version(), violations);
    }
}
