package com.ethicalsource.provenance.events;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.ethicalsource.contracts.EventTypes;
import com.ethicalsource.provenance.ledger.AssetRole;
import com.ethicalsource.provenance.ledger.LedgerType;
import com.ethicalsource.provenance.ledger.events.LedgerEventRecorded;
import com.ethicalsource.provenance.ledger.events.LedgerEventRecorded.EventAsset;
import io.micrometer.tracing.Tracer;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class EnvelopeMapperTest {

    private final EnvelopeMapper mapper = new EnvelopeMapper(() -> Tracer.NOOP);

    @Test
    void mapsTransformEventIntoEnvelope() {
        UUID id = UUID.randomUUID();
        UUID site = UUID.randomUUID();
        UUID in = UUID.randomUUID();
        UUID out = UUID.randomUUID();
        Instant at = Instant.parse("2026-12-12T09:30:00Z");
        String prev = "a".repeat(64);
        String hash = "b".repeat(64);
        var event = new LedgerEventRecorded(id, at, LedgerType.TRANSFORM, "SUP-001", site,
                List.of(new EventAsset(in, AssetRole.INPUT, "COTTON", new BigDecimal("12.500"), "kg"),
                        new EventAsset(out, AssetRole.OUTPUT, "YARN", new BigDecimal("1E+1"), "t")),
                null, hash, List.of(prev));

        var envelope = mapper.toEnvelope(event);

        assertThat(envelope.type()).isEqualTo(EventTypes.LEDGER_EVENT_RECORDED);
        assertThat(envelope.subject()).isEqualTo("SUP-001");
        assertThat(envelope.version()).isEqualTo(1);
        assertThat(envelope.eventId()).isEqualTo(id);
        assertThat(envelope.occurredAt()).isEqualTo(at);
        assertThat(envelope.producer()).isEqualTo("provenance-service");
        assertThat(envelope.traceparent()).isNull();
        @SuppressWarnings("unchecked")
        var payload = (Map<String, Object>) envelope.payload();
        assertThat(payload).containsEntry("eventId", id.toString())
                .containsEntry("ledgerType", "TRANSFORM")
                .containsEntry("actorSupplierId", "SUP-001")
                .containsEntry("siteId", site.toString())
                .containsEntry("hash", hash)
                .containsEntry("prevHashes", List.of(prev))
                .doesNotContainKey("consignedTo");
        assertThat(payload.get("assets")).isEqualTo(List.of(
                Map.of("id", in.toString(), "role", "INPUT", "material", "COTTON", "quantity", "12.500",
                        "unit", "kg"),
                Map.of("id", out.toString(), "role", "OUTPUT", "material", "YARN", "quantity", "10",
                        "unit", "t")));
    }

    @Test
    void cancelShipmentKeepsNullSiteAndOmitsConsignee() {
        var event = new LedgerEventRecorded(UUID.randomUUID(), Instant.now(), LedgerType.CANCEL_SHIPMENT, "SUP-001", null,
                List.of(new EventAsset(UUID.randomUUID(), AssetRole.SUBJECT, "COTTON", BigDecimal.ONE, "kg")),
                null, "c".repeat(64), List.of());

        @SuppressWarnings("unchecked")
        var payload = (Map<String, Object>) mapper.toEnvelope(event).payload();

        assertThat(payload).containsEntry("siteId", null).doesNotContainKey("consignedTo");
    }

    @Test
    void unmappedClassFailsLoudly() {
        assertThatThrownBy(() -> mapper.toEnvelope("not an event")).isInstanceOf(IllegalStateException.class);
        assertThatThrownBy(() -> mapper.typeOf(new Object())).isInstanceOf(IllegalStateException.class);
    }
}
