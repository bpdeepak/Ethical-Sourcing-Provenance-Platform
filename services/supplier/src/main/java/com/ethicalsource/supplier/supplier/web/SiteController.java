package com.ethicalsource.supplier.supplier.web;

import com.ethicalsource.platform.security.CurrentUser;
import com.ethicalsource.supplier.supplier.SupplierService;
import jakarta.validation.Valid;
import java.net.URI;
import java.util.UUID;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/suppliers/{supplierId}/sites")
class SiteController {

    private final SupplierService service;

    SiteController(SupplierService service) {
        this.service = service;
    }

    @PostMapping
    ResponseEntity<SiteResponse> add(CurrentUser user, @PathVariable String supplierId,
            @Valid @RequestBody SiteRequest body) {
        var site = service.addSite(user, supplierId, body.name(), body.kind(), body.latitude(), body.longitude());
        return ResponseEntity.created(URI.create("/api/suppliers/" + supplierId + "/sites/" + site.getId()))
                .body(SiteResponse.of(site));
    }

    @PutMapping("/{siteId}")
    SiteResponse update(CurrentUser user, @PathVariable String supplierId, @PathVariable UUID siteId,
            @Valid @RequestBody SiteRequest body) {
        var site = service.updateSite(user, supplierId, siteId, body.name(), body.kind(), body.latitude(),
                body.longitude());
        return SiteResponse.of(site);
    }

    @DeleteMapping("/{siteId}")
    ResponseEntity<Void> remove(CurrentUser user, @PathVariable String supplierId, @PathVariable UUID siteId) {
        service.removeSite(user, supplierId, siteId);
        return ResponseEntity.noContent().build();
    }
}
