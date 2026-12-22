package com.ethicalsource.compliance.rules.web;

import com.ethicalsource.compliance.rules.RuleService;
import com.ethicalsource.platform.security.CurrentUser;
import com.ethicalsource.platform.security.Role;
import java.util.List;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/compliance/rule-types")
class RuleTypeController {

    private final RuleService service;

    RuleTypeController(RuleService service) {
        this.service = service;
    }

    @GetMapping
    List<RuleTypeResponse> list(CurrentUser user) {
        user.requireAny(Role.OFFICER, Role.AUDITOR);
        return service.types().stream().map(RuleTypeResponse::of).toList();
    }
}
