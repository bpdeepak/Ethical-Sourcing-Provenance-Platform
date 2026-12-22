package com.ethicalsource.supplier.events;

import com.ethicalsource.contracts.EventEnvelope;
import com.ethicalsource.contracts.EventTypes;
import com.ethicalsource.platform.auditing.ActionRecorded;
import com.ethicalsource.supplier.certificate.events.CertificateExpired;
import com.ethicalsource.supplier.certificate.events.CertificateVerified;
import com.ethicalsource.supplier.supplier.events.SupplierApproved;
import com.ethicalsource.supplier.supplier.events.SupplierBanned;
import com.ethicalsource.supplier.supplier.events.SupplierRegistered;
import com.ethicalsource.supplier.supplier.events.SupplierReinstated;
import com.ethicalsource.supplier.supplier.events.SupplierRejected;
import com.ethicalsource.supplier.supplier.events.TrustScoreChanged;
import io.micrometer.tracing.Span;
import io.micrometer.tracing.TraceContext;
import io.micrometer.tracing.Tracer;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.function.Supplier;
import org.jspecify.annotations.Nullable;

/** Wraps domain events in the versioned contract envelope; the payload omits eventId and occurredAt. */
public class EnvelopeMapper {

    static final String PRODUCER = "supplier-service";
    static final int VERSION = 1;

    private static final Map<Class<?>, String> TYPES = Map.of(
            SupplierRegistered.class, EventTypes.SUPPLIER_REGISTERED,
            SupplierApproved.class, EventTypes.SUPPLIER_APPROVED,
            SupplierRejected.class, EventTypes.SUPPLIER_REJECTED,
            SupplierBanned.class, EventTypes.SUPPLIER_BANNED,
            SupplierReinstated.class, EventTypes.SUPPLIER_REINSTATED,
            CertificateVerified.class, EventTypes.CERTIFICATE_VERIFIED,
            CertificateExpired.class, EventTypes.CERTIFICATE_EXPIRED,
            TrustScoreChanged.class, EventTypes.TRUST_SCORE_CHANGED,
            ActionRecorded.class, EventTypes.ACTION_RECORDED);

    private final Supplier<@Nullable Tracer> tracer;

    // Lazy: the externalization config is built before the Tracer bean exists
    public EnvelopeMapper(Supplier<@Nullable Tracer> tracer) {
        this.tracer = tracer;
    }

    public EventEnvelope<Object> toEnvelope(Object event) {
        String type = typeOf(event);
        return switch (event) {
            case SupplierRegistered e -> envelope(e.eventId(), type, e.occurredAt(), e.supplierId(),
                    payload("supplierId", e.supplierId(), "name", e.name(), "country", e.country()));
            case SupplierApproved e -> envelope(e.eventId(), type, e.occurredAt(), e.supplierId(),
                    payload("supplierId", e.supplierId()));
            case SupplierRejected e -> envelope(e.eventId(), type, e.occurredAt(), e.supplierId(),
                    payload("supplierId", e.supplierId(), "reason", e.reason()));
            case SupplierBanned e -> envelope(e.eventId(), type, e.occurredAt(), e.supplierId(),
                    payload("supplierId", e.supplierId(), "reason", e.reason(), "automatic", e.automatic()));
            case SupplierReinstated e -> envelope(e.eventId(), type, e.occurredAt(), e.supplierId(),
                    payload("supplierId", e.supplierId(), "reason", e.reason()));
            case CertificateVerified e -> envelope(e.eventId(), type, e.occurredAt(), e.supplierId(),
                    payload("certificateId", e.certificateId().toString(), "supplierId", e.supplierId(),
                            "standard", e.standard(), "materials", e.materials(),
                            "validFrom", e.validFrom().toString(), "validTo", e.validTo().toString()));
            case CertificateExpired e -> envelope(e.eventId(), type, e.occurredAt(), e.supplierId(),
                    payload("certificateId", e.certificateId().toString(), "supplierId", e.supplierId(),
                            "standard", e.standard(), "validTo", e.validTo().toString()));
            case TrustScoreChanged e -> envelope(e.eventId(), type, e.occurredAt(), e.supplierId(),
                    payload("supplierId", e.supplierId(), "previousScore", e.previousScore(),
                            "newScore", e.newScore(), "reason", e.reason(), "cause", e.cause().name()));
            case ActionRecorded e -> envelope(e.eventId(), type, e.occurredAt(), e.subjectId(), e.payload());
            default -> throw unmapped(event);
        };
    }

    public String typeOf(Object event) {
        String type = TYPES.get(event.getClass());
        if (type == null) {
            throw unmapped(event);
        }
        return type;
    }

    private EventEnvelope<Object> envelope(java.util.UUID eventId, String type, java.time.Instant occurredAt,
            String subject, Map<String, Object> payload) {
        return new EventEnvelope<>(eventId, type, VERSION, occurredAt, currentTraceparent(), PRODUCER, subject,
                payload);
    }

    private static Map<String, Object> payload(Object... keysAndValues) {
        Map<String, Object> payload = new LinkedHashMap<>();
        for (int i = 0; i < keysAndValues.length; i += 2) {
            payload.put((String) keysAndValues[i], keysAndValues[i + 1]);
        }
        return payload;
    }

    // TODO(phase 7): traceparent is null on the outbox poller thread. Namastack's OutboxContextProvider can store it
    // in outbox_record.context, but Modulith's Kafka handler drops the record metadata before mapping runs.
    private @Nullable String currentTraceparent() {
        Tracer current = tracer.get();
        Span span = current == null ? null : current.currentSpan();
        if (span == null) {
            return null;
        }
        TraceContext ctx = span.context();
        if (ctx.traceId().isEmpty() || ctx.spanId().isEmpty()) {
            return null;
        }
        return "00-%s-%s-%s".formatted(ctx.traceId(), ctx.spanId(), Boolean.TRUE.equals(ctx.sampled()) ? "01" : "00");
    }

    private static IllegalStateException unmapped(Object event) {
        return new IllegalStateException("No envelope mapping for event " + event.getClass().getName());
    }
}
