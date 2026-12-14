package com.ethicalsource.compliance.directory.web;

import com.ethicalsource.compliance.directory.Auditor;
import com.ethicalsource.compliance.directory.AuditorDirectory;
import com.ethicalsource.platform.security.CurrentUser;
import com.ethicalsource.platform.security.Role;
import java.util.List;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/compliance/auditors")
class AuditorController {

    private final AuditorDirectory directory;

    AuditorController(AuditorDirectory directory) {
        this.directory = directory;
    }

    @GetMapping
    List<Auditor> list(CurrentUser user) {
        user.requireAny(Role.OFFICER);
        return directory.list();
    }
}
