package com.ethicalsource.supplier.trust;

import com.ethicalsource.supplier.certificate.events.CertificateExpired;
import com.ethicalsource.supplier.supplier.TrustInput.CertificateExpiredInput;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionalEventListener;

/** Turns domain events from other modules into trust adjustments. */
@Component
class TrustEventsListener {

    private final TrustScoreService service;

    TrustEventsListener(TrustScoreService service) {
        this.service = service;
    }

    // The event must be published inside a transaction, or this listener never fires and the event is dropped.
    // No transaction of its own: each retry attempt in apply() is the only transaction and connection in flight.
    // The registry still tracks and completes @TransactionalEventListener methods.
    @Async
    @TransactionalEventListener
    void on(CertificateExpired event) {
        service.apply(event.supplierId(), new CertificateExpiredInput(),
                event.standard() + " certificate expired on " + event.validTo(), event.eventId());
    }
}
