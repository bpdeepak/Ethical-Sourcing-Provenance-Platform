package com.ethicalsource.compliance.audits.web;

import com.ethicalsource.compliance.audits.AuditService;
import com.ethicalsource.compliance.audits.AuditStatus;
import com.ethicalsource.platform.security.CurrentUser;
import com.ethicalsource.platform.security.Role;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import java.util.UUID;
import org.springframework.data.web.PagedModel;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/compliance/audits")
class AuditController {

    private final AuditService service;

    AuditController(AuditService service) {
        this.service = service;
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    AuditResponse schedule(CurrentUser user, @Valid @RequestBody ScheduleAuditRequest body) {
        user.requireAny(Role.OFFICER);
        return AuditResponse.detail(service.schedule(body.toSchedule()));
    }

    @GetMapping
    PagedModel<AuditResponse> list(CurrentUser user,
            @RequestParam(required = false) AuditStatus status,
            @RequestParam(required = false) String supplierId,
            @RequestParam(defaultValue = "0") @Min(0) int page,
            @RequestParam(defaultValue = "20") @Min(1) @Max(100) int size) {
        user.requireAny(Role.OFFICER, Role.AUDITOR, Role.SUPPLIER);
        return new PagedModel<>(service.list(user, status, supplierId, page, size).map(AuditResponse::summary));
    }

    @GetMapping("/{id}")
    AuditResponse get(CurrentUser user, @PathVariable UUID id) {
        user.requireAny(Role.OFFICER, Role.AUDITOR, Role.SUPPLIER);
        return AuditResponse.detail(service.get(id, user));
    }

    @PostMapping("/{id}/start")
    AuditResponse start(CurrentUser user, @PathVariable UUID id) {
        user.requireAny(Role.AUDITOR);
        return AuditResponse.detail(service.start(id, user));
    }

    @PostMapping("/{id}/findings")
    @ResponseStatus(HttpStatus.CREATED)
    AuditResponse addFinding(CurrentUser user, @PathVariable UUID id, @Valid @RequestBody AddFindingRequest body) {
        user.requireAny(Role.AUDITOR);
        return AuditResponse.detail(service.addFinding(id, user, body.toFinding()));
    }

    @DeleteMapping("/{id}/findings/{findingId}")
    AuditResponse removeFinding(CurrentUser user, @PathVariable UUID id, @PathVariable UUID findingId) {
        user.requireAny(Role.AUDITOR);
        return AuditResponse.detail(service.removeFinding(id, findingId, user));
    }

    @PostMapping("/{id}/close")
    AuditResponse close(CurrentUser user, @PathVariable UUID id, @Valid @RequestBody CloseAuditRequest body) {
        user.requireAny(Role.AUDITOR);
        return AuditResponse.detail(service.close(id, user, body.outcome(), body.summary()));
    }

    @PostMapping("/{id}/cancel")
    AuditResponse cancel(CurrentUser user, @PathVariable UUID id, @Valid @RequestBody CancelAuditRequest body) {
        user.requireAny(Role.OFFICER);
        return AuditResponse.detail(service.cancel(id, user, body.reason()));
    }
}
