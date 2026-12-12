package com.ethicalsource.supplier.events;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.ethicalsource.contracts.EventTypes;
import com.ethicalsource.supplier.supplier.events.SupplierApproved;
import io.micrometer.tracing.Tracer;
import java.time.Instant;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class EnvelopeMapperTest {

    private final EnvelopeMapper mapper = new EnvelopeMapper(() -> Tracer.NOOP);

    @Test
    void mapsApprovedEventIntoEnvelope() {
        UUID id = UUID.randomUUID();
        Instant at = Instant.parse("2026-12-12T09:30:00Z");

        var envelope = mapper.toEnvelope(new SupplierApproved(id, at, "SUP-001"));

        assertThat(envelope.type()).isEqualTo(EventTypes.SUPPLIER_APPROVED);
        assertThat(envelope.subject()).isEqualTo("SUP-001");
        assertThat(envelope.version()).isEqualTo(1);
        assertThat(envelope.eventId()).isEqualTo(id);
        assertThat(envelope.occurredAt()).isEqualTo(at);
        assertThat(envelope.producer()).isEqualTo("supplier-service");
        assertThat(envelope.traceparent()).isNull();
        assertThat(envelope.payload()).isEqualTo(Map.of("supplierId", "SUP-001"));
    }

    @Test
    void mappingTwiceKeepsTheSameEventId() {
        var event = new SupplierApproved(UUID.randomUUID(), Instant.now(), "SUP-001");

        assertThat(mapper.toEnvelope(event).eventId()).isEqualTo(mapper.toEnvelope(event).eventId());
    }

    @Test
    void unmappedClassFailsLoudly() {
        assertThatThrownBy(() -> mapper.toEnvelope("not an event"))
                .isInstanceOf(IllegalStateException.class);
        assertThatThrownBy(() -> mapper.typeOf(new Object()))
                .isInstanceOf(IllegalStateException.class);
    }
}
