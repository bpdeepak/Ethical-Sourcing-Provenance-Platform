package com.ethicalsource.compliance.events;

import static org.assertj.core.api.Assertions.assertThat;

import com.ethicalsource.compliance.alerts.events.AlertRaised;
import com.ethicalsource.compliance.audits.events.AuditClosed;
import com.ethicalsource.compliance.audits.events.AuditScheduled;
import com.ethicalsource.compliance.rules.events.RuleViolated;
import com.ethicalsource.contracts.ContractSchemas;
import io.micrometer.tracing.Tracer;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;
import org.junit.jupiter.api.Test;
import org.springframework.context.annotation.ClassPathScanningCandidateComponentProvider;
import org.springframework.core.type.filter.AnnotationTypeFilter;
import org.springframework.modulith.events.Externalized;
import tools.jackson.databind.json.JsonMapper;

class ComplianceEventsContractTest {

    private static final UUID ID = UUID.fromString("7f0c1d2e-3a4b-4c5d-8e6f-0123456789ab");
    private static final Instant AT = Instant.parse("2026-12-12T09:30:00Z");

    private final EnvelopeMapper mapper = new EnvelopeMapper(() -> Tracer.NOOP);
    private final JsonMapper json = JsonMapper.builder().build();

    private final List<Object> samples = List.of(
            new RuleViolated(ID, AT, ID, ID, "YIELD_EXCEEDED", "SUP-001", "HIGH", true, ID,
                    Map.of("inputTotal", "100")),
            new RuleViolated(ID, AT, ID, ID, "CERTIFICATE_EXPIRING", "SUP-001", "LOW", false, null, Map.of()),
            new AlertRaised(ID, AT, ID, ID, "TRUST_SCORE_BELOW", "SUP-001", "MEDIUM", "Acme trust score fell below 50",
                    ID),
            new AuditScheduled(ID, AT, ID, "SUP-001", null, "SMETA", ID.toString(), LocalDate.parse("2026-12-20")),
            new AuditScheduled(ID, AT, ID, "SUP-001", ID.toString(), "SMETA", ID.toString(),
                    LocalDate.parse("2026-12-20")),
            new AuditClosed(ID, AT, ID, "SUP-001", "SMETA", "FAILED", 0, 1, 1));

    @Test
    void everyExternalizedEventMapsToAValidEnvelope() {
        for (Object event : samples) {
            var node = json.valueToTree(mapper.toEnvelope(event));

            assertThat(ContractSchemas.validate(mapper.typeOf(event), 1, node))
                    .as(event.getClass().getSimpleName())
                    .isEmpty();
            assertThat(node.get("producer").asString()).isEqualTo("compliance-service");
            assertThat(node.get("subject").asString()).isEqualTo("SUP-001");
        }
    }

    @Test
    void noExternalizedEventIsMissingFromTheSamples() {
        var scanner = new ClassPathScanningCandidateComponentProvider(false);
        scanner.addIncludeFilter(new AnnotationTypeFilter(Externalized.class));
        Set<String> externalized = scanner.findCandidateComponents("com.ethicalsource.compliance").stream()
                .map(bd -> bd.getBeanClassName())
                .collect(Collectors.toSet());
        Set<String> sampled = samples.stream().map(e -> e.getClass().getName()).collect(Collectors.toSet());

        assertThat(externalized).isNotEmpty().isEqualTo(sampled);
    }
}
