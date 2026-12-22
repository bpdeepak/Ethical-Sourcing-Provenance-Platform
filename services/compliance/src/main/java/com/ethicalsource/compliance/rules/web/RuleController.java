package com.ethicalsource.compliance.rules.web;

import com.ethicalsource.compliance.rules.RuleService;
import com.ethicalsource.platform.security.CurrentUser;
import com.ethicalsource.platform.security.Role;
import jakarta.validation.Valid;
import java.util.List;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/compliance/rules")
class RuleController {

    private final RuleService service;

    RuleController(RuleService service) {
        this.service = service;
    }

    @GetMapping
    List<RuleResponse> list(CurrentUser user) {
        user.requireAny(Role.OFFICER);
        return service.list().stream().map(r -> RuleResponse.of(r, service.paramsOf(r))).toList();
    }

    @GetMapping("/{id}")
    RuleResponse get(CurrentUser user, @PathVariable UUID id) {
        user.requireAny(Role.OFFICER);
        var rule = service.get(id);
        return RuleResponse.of(rule, service.paramsOf(rule));
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    RuleResponse create(CurrentUser user, @Valid @RequestBody CreateRuleRequest request) {
        user.requireAny(Role.OFFICER);
        var rule = service.create(request.type(), request.name(), request.severity(), request.params());
        return RuleResponse.of(rule, service.paramsOf(rule));
    }

    @PutMapping("/{id}")
    RuleResponse update(CurrentUser user, @PathVariable UUID id, @Valid @RequestBody UpdateRuleRequest request) {
        user.requireAny(Role.OFFICER);
        var rule = service.update(id, request.name(), request.severity(), request.params(), request.enabled(),
                request.version());
        return RuleResponse.of(rule, service.paramsOf(rule));
    }
}
