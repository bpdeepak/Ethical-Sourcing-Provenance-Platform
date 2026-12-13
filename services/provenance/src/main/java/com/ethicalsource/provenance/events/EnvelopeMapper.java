package com.ethicalsource.provenance.events;

import com.ethicalsource.contracts.EventEnvelope;
import com.ethicalsource.contracts.EventTypes;
import com.ethicalsource.provenance.ledger.events.LedgerEventRecorded;
import io.micrometer.tracing.Span;
import io.micrometer.tracing.TraceContext;
import io.micrometer.tracing.Tracer;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Supplier;
import org.jspecify.annotations.Nullable;

/** Wraps domain events in the versioned contract envelope; the payload repeats eventId per the schema. */
public class EnvelopeMapper {

    static final String PRODUCER = "provenance-service";
    static final int VERSION = 1;

    private final Supplier<@Nullable Tracer> tracer;

    // Lazy: the externalization config is built before the Tracer bean exists
    public EnvelopeMapper(Supplier<@Nullable Tracer> tracer) {
        this.tracer = tracer;
    }

    public EventEnvelope<Object> toEnvelope(Object event) {
        return switch (event) {
            case LedgerEventRecorded e -> envelope(e.eventId(), typeOf(event), e.occurredAt(), e.actorSupplierId(),
                    ledgerPayload(e));
            default -> throw unmapped(event);
        };
    }

    public String typeOf(Object event) {
        if (event instanceof LedgerEventRecorded) {
            return EventTypes.LEDGER_EVENT_RECORDED;
        }
        throw unmapped(event);
    }

    private static Map<String, Object> ledgerPayload(LedgerEventRecorded e) {
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("eventId", e.eventId().toString());
        payload.put("ledgerType", e.type().name());
        payload.put("actorSupplierId", e.actorSupplierId());
        payload.put("siteId", e.siteId() == null ? null : e.siteId().toString());
        payload.put("assets", assets(e.assets()));
        if (e.consignedTo() != null) {
            payload.put("consignedTo", e.consignedTo());
        }
        payload.put("hash", e.hash());
        payload.put("prevHashes", e.prevHashes());
        return payload;
    }

    private static List<Map<String, Object>> assets(List<LedgerEventRecorded.EventAsset> assets) {
        return assets.stream().map(a -> {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("id", a.id().toString());
            m.put("role", a.role().name());
            m.put("material", a.material());
            m.put("quantity", a.quantity().toPlainString());
            m.put("unit", a.unit());
            return m;
        }).toList();
    }

    private EventEnvelope<Object> envelope(UUID eventId, String type, Instant occurredAt, String subject,
            Map<String, Object> payload) {
        return new EventEnvelope<>(eventId, type, VERSION, occurredAt, currentTraceparent(), PRODUCER, subject,
                payload);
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
