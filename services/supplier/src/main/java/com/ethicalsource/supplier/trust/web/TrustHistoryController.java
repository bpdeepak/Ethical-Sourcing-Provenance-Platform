package com.ethicalsource.supplier.trust.web;

import com.ethicalsource.platform.security.CurrentUser;
import com.ethicalsource.supplier.trust.TrustScoreService;
import java.util.List;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/suppliers/{supplierId}/trust-score")
class TrustHistoryController {

    private final TrustScoreService service;

    TrustHistoryController(TrustScoreService service) {
        this.service = service;
    }

    @GetMapping("/history")
    List<TrustChangeResponse> history(CurrentUser user, @PathVariable String supplierId) {
        return service.history(user, supplierId).stream().map(TrustChangeResponse::of).toList();
    }
}
