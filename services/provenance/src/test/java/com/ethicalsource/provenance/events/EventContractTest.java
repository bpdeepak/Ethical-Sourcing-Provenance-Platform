package com.ethicalsource.provenance.events;

import static org.assertj.core.api.Assertions.assertThat;

import com.ethicalsource.contracts.ContractSchemas;
import com.ethicalsource.provenance.ledger.AssetRole;
import com.ethicalsource.provenance.ledger.LedgerType;
import com.ethicalsource.provenance.ledger.events.LedgerEventRecorded;
import com.ethicalsource.provenance.ledger.events.LedgerEventRecorded.EventAsset;
import io.micrometer.tracing.Tracer;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;
import org.junit.jupiter.api.Test;
import org.springframework.context.annotation.ClassPathScanningCandidateComponentProvider;
import org.springframework.core.type.filter.AnnotationTypeFilter;
import org.springframework.modulith.events.Externalized;
import tools.jackson.databind.json.JsonMapper;

class EventContractTest {

    private static final Instant AT = Instant.parse("2026-12-12T09:30:00Z");
    private static final String HASH = "a".repeat(64);

    private final EnvelopeMapper mapper = new EnvelopeMapper(() -> Tracer.NOOP);
    private final JsonMapper json = JsonMapper.builder().build();

    private static LedgerEventRecorded sample(LedgerType type) {
        UUID site = type == LedgerType.CANCEL_SHIPMENT ? null : UUID.randomUUID();
        boolean transform = type == LedgerType.TRANSFORM;
        List<EventAsset> assets = transform
                ? List.of(asset(AssetRole.INPUT, "12.500"), asset(AssetRole.OUTPUT, "10"))
                : List.of(asset(AssetRole.SUBJECT, "12.500"));
        String consignedTo = type == LedgerType.SHIP ? "SUP-002" : null;
        List<String> prev = type == LedgerType.CREATE ? List.of() : List.of(HASH);
        return new LedgerEventRecorded(UUID.randomUUID(), AT, type, "SUP-001", site, assets, consignedTo, HASH, prev);
    }

    private static EventAsset asset(AssetRole role, String quantity) {
        return new EventAsset(UUID.randomUUID(), role, "COTTON", new BigDecimal(quantity), "kg");
    }

    @Test
    void everyLedgerTypeMapsToAValidEnvelope() throws Exception {
        for (LedgerType type : LedgerType.values()) {
            var event = sample(type);
            var node = json.valueToTree(mapper.toEnvelope(event));

            assertThat(ContractSchemas.validate(mapper.typeOf(event), 1, node)).as(type.name()).isEmpty();
        }
    }

    @Test
    void sampleCoversEveryLedgerType() {
        assertThat(Set.of(LedgerType.values())).containsExactlyInAnyOrder(LedgerType.CREATE, LedgerType.TRANSFORM,
                LedgerType.SHIP, LedgerType.RECEIVE, LedgerType.CANCEL_SHIPMENT);
    }

    @Test
    void noExternalizedEventIsMissingFromTheMapper() {
        var scanner = new ClassPathScanningCandidateComponentProvider(false);
        scanner.addIncludeFilter(new AnnotationTypeFilter(Externalized.class));
        Set<String> externalized = scanner.findCandidateComponents("com.ethicalsource.provenance").stream()
                .map(bd -> bd.getBeanClassName())
                .collect(Collectors.toSet());

        assertThat(externalized).containsExactly(LedgerEventRecorded.class.getName());
    }
}
