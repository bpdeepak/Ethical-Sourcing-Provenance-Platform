package com.ethicalsource.supplier.certificate.web;

import com.ethicalsource.platform.security.CurrentUser;
import com.ethicalsource.supplier.certificate.CertificateService;
import jakarta.validation.Valid;
import java.net.URI;
import java.util.List;
import java.util.UUID;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/suppliers/{supplierId}/certificates")
class CertificateController {

    private final CertificateService service;

    CertificateController(CertificateService service) {
        this.service = service;
    }

    @PostMapping
    ResponseEntity<CertificateResponse> submit(CurrentUser user, @PathVariable String supplierId,
            @Valid @RequestBody SubmitCertificateRequest body) {
        var c = service.submit(user, supplierId, body.standard(), body.certificateNumber(), body.issuer(),
                body.materials(), body.validFrom(), body.validTo());
        return ResponseEntity.created(URI.create("/api/suppliers/" + supplierId + "/certificates/" + c.getId()))
                .body(CertificateResponse.of(c));
    }

    @GetMapping
    List<CertificateResponse> list(CurrentUser user, @PathVariable String supplierId) {
        return service.list(user, supplierId).stream().map(CertificateResponse::of).toList();
    }

    @PostMapping("/{certId}/verify")
    CertificateResponse verify(CurrentUser user, @PathVariable String supplierId, @PathVariable UUID certId) {
        return CertificateResponse.of(service.verify(user, supplierId, certId));
    }

    @PostMapping("/{certId}/reject")
    CertificateResponse reject(CurrentUser user, @PathVariable String supplierId, @PathVariable UUID certId,
            @Valid @RequestBody RejectCertificateRequest body) {
        return CertificateResponse.of(service.reject(user, supplierId, certId, body.reason()));
    }
}
