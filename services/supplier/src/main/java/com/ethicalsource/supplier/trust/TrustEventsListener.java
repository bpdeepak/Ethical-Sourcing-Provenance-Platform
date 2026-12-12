package com.ethicalsource.supplier.trust;

import com.ethicalsource.supplier.certificate.events.CertificateExpired;
import com.ethicalsource.supplier.supplier.TrustCause;
import org.springframework.modulith.events.ApplicationModuleListener;
import org.springframework.stereotype.Component;

/** Turns domain events from other modules into trust adjustments. */
@Component
class TrustEventsListener {

    private final TrustScoreService service;

    TrustEventsListener(TrustScoreService service) {
        this.service = service;
    }

    @ApplicationModuleListener
    void on(CertificateExpired event) {
        service.apply(event.supplierId(), TrustCause.CERTIFICATE_EXPIRED,
                event.standard() + " certificate expired on " + event.validTo(), event.eventId());
    }
}
