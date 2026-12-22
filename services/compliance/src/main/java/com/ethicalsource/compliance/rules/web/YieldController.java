package com.ethicalsource.compliance.rules.web;

import com.ethicalsource.compliance.rules.YieldReferenceSource;
import com.ethicalsource.platform.security.CurrentUser;
import com.ethicalsource.platform.security.Role;
import java.util.List;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/compliance/yields")
class YieldController {

    private final YieldReferenceSource source;

    YieldController(YieldReferenceSource source) {
        this.source = source;
    }

    @GetMapping
    List<YieldResponse> list(CurrentUser user) {
        user.requireAny(Role.OFFICER, Role.AUDITOR);
        return source.rows().stream().map(YieldResponse::of).toList();
    }
}
