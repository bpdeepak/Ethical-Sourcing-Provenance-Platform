package com.ethicalsource.platform.events;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Instant;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class EnvelopeParserTest {

    private static final String VALID = """
            {"eventId":"7f0c1d2e-3a4b-4c5d-8e6f-0123456789ab","type":"supplier.SupplierApproved","version":1,
             "occurredAt":"2026-12-12T09:30:00Z","producer":"supplier-service","subject":"SUP-001",
             "payload":{"supplierId":"SUP-001"}}""";

    @Test
    void parsesAValidEnvelope() {
        IncomingEvent event = EnvelopeParser.parse(VALID);

        assertThat(event.eventId()).isEqualTo(UUID.fromString("7f0c1d2e-3a4b-4c5d-8e6f-0123456789ab"));
        assertThat(event.type()).isEqualTo("supplier.SupplierApproved");
        assertThat(event.version()).isEqualTo(1);
        assertThat(event.occurredAt()).isEqualTo(Instant.parse("2026-12-12T09:30:00Z"));
        assertThat(event.subject()).isEqualTo("SUP-001");
        assertThat(event.payload().get("supplierId").asString()).isEqualTo("SUP-001");
    }

    @Test
    void rejectsNonJson() {
        assertThatThrownBy(() -> EnvelopeParser.parse("not json")).isInstanceOf(PoisonEventException.class);
    }

    @Test
    void rejectsAMissingEventId() {
        String json = VALID.replace("\"eventId\":\"7f0c1d2e-3a4b-4c5d-8e6f-0123456789ab\",", "");
        assertThatThrownBy(() -> EnvelopeParser.parse(json))
                .isInstanceOf(PoisonEventException.class)
                .hasMessageContaining("eventId");
    }

    @Test
    void rejectsAWrongPayloadField() {
        String json = VALID.replace("supplierId\":\"SUP-001\"}}", "supplierName\":\"x\"}}");
        assertThatThrownBy(() -> EnvelopeParser.parse(json)).isInstanceOf(PoisonEventException.class);
    }

    @Test
    void rejectsAnUnknownType() {
        String json = VALID.replace("supplier.SupplierApproved", "supplier.Nope");
        assertThatThrownBy(() -> EnvelopeParser.parse(json))
                .isInstanceOf(PoisonEventException.class)
                .hasMessageContaining("supplier.Nope");
    }

    @Test
    void rejectsATombstone() {
        assertThatThrownBy(() -> EnvelopeParser.parse(null)).isInstanceOf(PoisonEventException.class);
    }

    @Test
    void rejectsATypeThatLeavesTheSchemaFolder() {
        String json = VALID.replace("supplier.SupplierApproved", "../schemas/supplier.SupplierApproved");
        assertThatThrownBy(() -> EnvelopeParser.parse(json)).isInstanceOf(PoisonEventException.class);
        assertThat(EnvelopeParser.knows("../schemas/supplier.SupplierApproved", 1)).isFalse();
    }

    @Test
    void rejectsABadTimestampOrId() {
        // the last offset passes the schema's date-time format but java.time refuses it
        for (String occurredAt : new String[] {"yesterday", "2026-12-12T09:30:00+23:00"}) {
            String json = VALID.replace("2026-12-12T09:30:00Z", occurredAt);
            assertThatThrownBy(() -> EnvelopeParser.parse(json)).isInstanceOf(PoisonEventException.class);
        }
        String badId = VALID.replace("7f0c1d2e-3a4b-4c5d-8e6f-0123456789ab", "not-a-uuid");
        assertThatThrownBy(() -> EnvelopeParser.parse(badId)).isInstanceOf(PoisonEventException.class);
    }

    @Test
    void knowsOnlyShippedSchemas() {
        assertThat(EnvelopeParser.knows("supplier.SupplierApproved", 1)).isTrue();
        assertThat(EnvelopeParser.knows("supplier.SupplierApproved", 2)).isFalse();
    }
}
