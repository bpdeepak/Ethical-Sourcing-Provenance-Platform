package com.ethicalsource.compliance.events;

import com.ethicalsource.compliance.alerts.events.AlertRaised;
import com.ethicalsource.compliance.audits.events.AuditClosed;
import com.ethicalsource.compliance.audits.events.AuditScheduled;
import com.ethicalsource.compliance.rules.events.RuleViolated;
import com.ethicalsource.contracts.EventEnvelope;
import com.ethicalsource.contracts.EventTypes;
import com.ethicalsource.platform.auditing.ActionRecorded;
import io.micrometer.tracing.Span;
import io.micrometer.tracing.TraceContext;
import io.micrometer.tracing.Tracer;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;
import java.util.function.Supplier;
import org.jspecify.annotations.Nullable;

/** Wraps domain events in the versioned contract envelope; the payload omits eventId and occurredAt. */
public class EnvelopeMapper {

    static final String PRODUCER = "compliance-service";
    static final int VERSION = 1;

    private static final Map<Class<?>, String> TYPES = Map.of(
            RuleViolated.class, EventTypes.RULE_VIOLATED,
            AlertRaised.class, EventTypes.ALERT_RAISED,
            AuditScheduled.class, EventTypes.AUDIT_SCHEDULED,
            AuditClosed.class, EventTypes.AUDIT_CLOSED,
            ActionRecorded.class, EventTypes.ACTION_RECORDED);

    private final Supplier<@Nullable Tracer> tracer;

    // Lazy: the externalization config is built before the Tracer bean exists
    public EnvelopeMapper(Supplier<@Nullable Tracer> tracer) {
        this.tracer = tracer;
    }

    public EventEnvelope<Object> toEnvelope(Object event) {
        String type = typeOf(event);
        return switch (event) {
            case RuleViolated e -> envelope(e.eventId(), type, e.occurredAt(), e.supplierId(),
                    payload("violationId", e.violationId().toString(), "ruleId", e.ruleId().toString(),
                            "ruleType", e.ruleType(), "supplierId", e.supplierId(), "severity", e.severity(),
                            "affectsTrust", e.affectsTrust(),
                            "sourceEventId", e.sourceEventId() == null ? null : e.sourceEventId().toString(),
                            "evidence", e.evidence()));
            case AlertRaised e -> envelope(e.eventId(), type, e.occurredAt(), e.supplierId(),
                    payload("alertId", e.alertId().toString(), "ruleId", e.ruleId().toString(),
                            "ruleType", e.ruleType(), "supplierId", e.supplierId(), "severity", e.severity(),
                            "title", e.title(), "violationId", e.violationId().toString()));
            case AuditScheduled e -> envelope(e.eventId(), type, e.occurredAt(), e.supplierId(),
                    payload("auditId", e.auditId().toString(), "supplierId", e.supplierId(), "siteId", e.siteId(),
                            "standard", e.standard(), "auditorId", e.auditorId(), "dueDate", e.dueDate().toString()));
            case AuditClosed e -> envelope(e.eventId(), type, e.occurredAt(), e.supplierId(),
                    payload("auditId", e.auditId().toString(), "supplierId", e.supplierId(), "standard", e.standard(),
                            "outcome", e.outcome(),
                            "findings", Map.of("minor", e.minor(), "major", e.major(), "critical", e.critical())));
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

    private EventEnvelope<Object> envelope(UUID eventId, String type, Instant occurredAt, String subject,
            Map<String, Object> payload) {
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

    // Null on the outbox poller thread, as in supplier (phase 7 follow-up)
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
