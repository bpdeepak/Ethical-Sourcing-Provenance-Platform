package com.ethicalsource.compliance.views;

import com.ethicalsource.compliance.inbox.ProcessedEvents;
import com.ethicalsource.contracts.EventTypes;
import com.ethicalsource.platform.events.IncomingEvent;
import com.ethicalsource.platform.events.PoisonEventException;
import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.JsonNode;

/** Applies one supplier event to the views, once, in a single transaction. */
@Service
class SupplierViewProjector {

    private static final Logger log = LoggerFactory.getLogger(SupplierViewProjector.class);

    private final ProcessedEvents processed;
    private final ViewQueries views;
    private final ApplicationEventPublisher publisher;

    SupplierViewProjector(ProcessedEvents processed, ViewQueries views, ApplicationEventPublisher publisher) {
        this.processed = processed;
        this.views = views;
        this.publisher = publisher;
    }

    @Transactional
    void apply(IncomingEvent event) {
        if (!processed.markIfNew(SupplierEventsListener.GROUP, event.eventId())) {
            log.debug("Skipping already processed event {}", event.eventId());
            return;
        }
        JsonNode p = event.payload();
        var at = event.occurredAt();
        switch (event.type()) {
            case EventTypes.SUPPLIER_REGISTERED -> views.insertSupplier(text(p, "supplierId"), text(p, "name"), at);
            case EventTypes.SUPPLIER_APPROVED, EventTypes.SUPPLIER_REINSTATED ->
                    views.setStatus(text(p, "supplierId"), "APPROVED", at);
            case EventTypes.SUPPLIER_REJECTED -> views.setStatus(text(p, "supplierId"), "REJECTED", at);
            case EventTypes.SUPPLIER_BANNED -> views.setStatus(text(p, "supplierId"), "BANNED", at);
            case EventTypes.TRUST_SCORE_CHANGED -> views.setTrustScore(text(p, "supplierId"), integer(p, "newScore"), at);
            case EventTypes.CERTIFICATE_VERIFIED -> views.upsertCertificate(uuid(p, "certificateId"),
                    text(p, "supplierId"), text(p, "standard"), materials(p), date(p, "validTo"), "VALID");
            case EventTypes.CERTIFICATE_EXPIRED -> views.expireCertificate(uuid(p, "certificateId"),
                    text(p, "supplierId"), text(p, "standard"), date(p, "validTo"));
            default -> {
                log.debug("Ignoring {} event {}", event.type(), event.eventId());
                return;
            }
        }
        publisher.publishEvent(new SupplierEventReceived(event));
    }

    private static JsonNode field(JsonNode payload, String name) {
        JsonNode node = payload.get(name);
        if (node == null || node.isNull()) {
            throw new PoisonEventException("Payload is missing " + name);
        }
        return node;
    }

    private static String text(JsonNode payload, String name) {
        JsonNode node = field(payload, name);
        if (!node.isString()) {
            throw new PoisonEventException("Payload field " + name + " is not a string");
        }
        return node.asString();
    }

    private static int integer(JsonNode payload, String name) {
        JsonNode node = field(payload, name);
        if (!node.isInt()) {
            throw new PoisonEventException("Payload field " + name + " is not an integer");
        }
        return node.asInt();
    }

    private static UUID uuid(JsonNode payload, String name) {
        try {
            return UUID.fromString(text(payload, name));
        } catch (IllegalArgumentException e) {
            throw new PoisonEventException("Payload field " + name + " is not a UUID", e);
        }
    }

    private static LocalDate date(JsonNode payload, String name) {
        try {
            return LocalDate.parse(text(payload, name));
        } catch (DateTimeParseException e) {
            throw new PoisonEventException("Payload field " + name + " is not a date", e);
        }
    }

    private static List<String> materials(JsonNode payload) {
        JsonNode node = field(payload, "materials");
        if (!node.isArray()) {
            throw new PoisonEventException("Payload field materials is not an array");
        }
        var out = new ArrayList<String>();
        node.forEach(m -> out.add(m.asString()));
        return out;
    }
}
