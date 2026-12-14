package com.ethicalsource.compliance.audits.web;

import com.ethicalsource.compliance.audits.AuditService.Schedule;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import java.time.LocalDate;
import java.util.UUID;
import org.jspecify.annotations.Nullable;

public record ScheduleAuditRequest(
        @NotNull @Pattern(regexp = "^SUP-[0-9]{3,}$") String supplierId,
        @Nullable UUID siteId,
        @NotNull @Pattern(regexp = "^[A-Z][A-Z_]{1,31}$") String standard,
        @NotBlank String scope,
        @NotBlank String auditorId,
        @NotNull LocalDate dueDate) {

    Schedule toSchedule() {
        return new Schedule(supplierId, siteId == null ? null : siteId.toString(), standard, scope, auditorId,
                dueDate);
    }
}
