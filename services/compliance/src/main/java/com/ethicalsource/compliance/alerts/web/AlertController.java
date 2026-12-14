package com.ethicalsource.compliance.alerts.web;

import com.ethicalsource.compliance.alerts.AlertService;
import com.ethicalsource.compliance.alerts.AlertStatus;
import com.ethicalsource.compliance.rules.Severity;
import com.ethicalsource.platform.security.CurrentUser;
import com.ethicalsource.platform.security.Role;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import java.util.UUID;
import org.springframework.data.web.PagedModel;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/compliance/alerts")
class AlertController {

    private final AlertService service;

    AlertController(AlertService service) {
        this.service = service;
    }

    @GetMapping
    PagedModel<AlertResponse> list(CurrentUser user,
            @RequestParam(required = false) AlertStatus status,
            @RequestParam(required = false) Severity severity,
            @RequestParam(required = false) String supplierId,
            @RequestParam(defaultValue = "0") @Min(0) int page,
            @RequestParam(defaultValue = "20") @Min(1) @Max(100) int size) {
        user.requireAny(Role.OFFICER);
        return new PagedModel<>(service.list(status, severity, supplierId, page, size).map(AlertResponse::summary));
    }

    @GetMapping("/{id}")
    AlertResponse get(CurrentUser user, @PathVariable UUID id) {
        user.requireAny(Role.OFFICER);
        return AlertResponse.detail(service.get(id));
    }

    @PostMapping("/{id}/acknowledge")
    AlertResponse acknowledge(CurrentUser user, @PathVariable UUID id, @Valid @RequestBody AlertActionRequest body) {
        user.requireAny(Role.OFFICER);
        return AlertResponse.detail(service.acknowledge(id, user.userId(), body.version()));
    }

    @PostMapping("/{id}/resolve")
    AlertResponse resolve(CurrentUser user, @PathVariable UUID id, @Valid @RequestBody AlertActionRequest.Noted body) {
        user.requireAny(Role.OFFICER);
        return AlertResponse.detail(service.resolve(id, user.userId(), body.note(), body.version()));
    }

    @PostMapping("/{id}/dismiss")
    AlertResponse dismiss(CurrentUser user, @PathVariable UUID id, @Valid @RequestBody AlertActionRequest.Noted body) {
        user.requireAny(Role.OFFICER);
        return AlertResponse.detail(service.dismiss(id, user.userId(), body.note(), body.version()));
    }
}
