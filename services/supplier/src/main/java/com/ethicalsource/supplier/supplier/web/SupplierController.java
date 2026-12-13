package com.ethicalsource.supplier.supplier.web;

import com.ethicalsource.platform.security.CurrentUser;
import com.ethicalsource.supplier.supplier.SupplierService;
import com.ethicalsource.supplier.supplier.SupplierStatus;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import java.net.URI;
import org.springframework.data.web.PagedModel;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/suppliers")
class SupplierController {

    private final SupplierService service;

    SupplierController(SupplierService service) {
        this.service = service;
    }

    @PostMapping
    ResponseEntity<SupplierResponse> create(CurrentUser user, @Valid @RequestBody CreateSupplierRequest request) {
        var supplier = service.register(user, request.name(), request.country(), request.contactEmail());
        return ResponseEntity.created(URI.create("/api/suppliers/" + supplier.getId()))
                .body(SupplierResponse.of(supplier));
    }

    @GetMapping
    PagedModel<SupplierSummary> list(CurrentUser user,
            @RequestParam(required = false) SupplierStatus status,
            @RequestParam(required = false) String q,
            @RequestParam(defaultValue = "0") @Min(0) int page,
            @RequestParam(defaultValue = "20") @Min(1) @Max(100) int size) {
        return new PagedModel<>(service.list(user, status, q, page, size));
    }

    @GetMapping("/{id}")
    SupplierResponse get(CurrentUser user, @PathVariable String id) {
        return SupplierResponse.of(service.get(user, id));
    }

    @PostMapping("/{id}/approve")
    SupplierResponse approve(CurrentUser user, @PathVariable String id) {
        return SupplierResponse.of(service.approve(user, id));
    }

    @PostMapping("/{id}/reject")
    SupplierResponse reject(CurrentUser user, @PathVariable String id, @Valid @RequestBody ReasonRequest body) {
        return SupplierResponse.of(service.reject(user, id, body.reason()));
    }

    @PostMapping("/{id}/ban")
    SupplierResponse ban(CurrentUser user, @PathVariable String id, @Valid @RequestBody ReasonRequest body) {
        return SupplierResponse.of(service.ban(user, id, body.reason()));
    }

    @PostMapping("/{id}/reinstate")
    SupplierResponse reinstate(CurrentUser user, @PathVariable String id, @Valid @RequestBody ReasonRequest body) {
        return SupplierResponse.of(service.reinstate(user, id, body.reason()));
    }

    @PutMapping("/{id}/profile")
    SupplierResponse updateProfile(CurrentUser user, @PathVariable String id,
            @Valid @RequestBody UpdateProfileRequest body) {
        return SupplierResponse.of(service.updateProfile(user, id, body.name(), body.contactEmail()));
    }
}
