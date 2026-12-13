package com.ethicalsource.supplier.eligibility.web;

import com.ethicalsource.platform.security.CurrentUser;
import com.ethicalsource.supplier.eligibility.Eligibility;
import com.ethicalsource.supplier.eligibility.EligibilityService;
import java.util.UUID;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
class EligibilityController {

    private final EligibilityService service;

    EligibilityController(EligibilityService service) {
        this.service = service;
    }

    // Optional here so a missing parameter yields the same 400 as a blank one.
    @GetMapping("/api/suppliers/{id}/eligibility")
    Eligibility eligibility(CurrentUser user, @PathVariable String id,
            @RequestParam(required = false) String material,
            @RequestParam(required = false) UUID site) {
        return service.check(user, id, material, site);
    }
}
