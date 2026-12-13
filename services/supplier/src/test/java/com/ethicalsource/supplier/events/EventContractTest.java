package com.ethicalsource.supplier.events;

import static org.assertj.core.api.Assertions.assertThat;

import com.ethicalsource.contracts.ContractSchemas;
import com.ethicalsource.supplier.certificate.events.CertificateExpired;
import com.ethicalsource.supplier.certificate.events.CertificateVerified;
import com.ethicalsource.supplier.supplier.events.SupplierApproved;
import com.ethicalsource.supplier.supplier.events.SupplierBanned;
import com.ethicalsource.supplier.supplier.events.SupplierRegistered;
import com.ethicalsource.supplier.supplier.events.SupplierReinstated;
import com.ethicalsource.supplier.supplier.events.SupplierRejected;
import com.ethicalsource.supplier.supplier.events.TrustScoreChanged;
import com.ethicalsource.supplier.supplier.TrustCause;
import io.micrometer.tracing.Tracer;
import java.time.Instant;
import java.time.LocalDate;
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

    private static final UUID ID = UUID.fromString("7f0c1d2e-3a4b-4c5d-8e6f-0123456789ab");
    private static final Instant AT = Instant.parse("2026-12-12T09:30:00Z");

    private final EnvelopeMapper mapper = new EnvelopeMapper(() -> Tracer.NOOP);
    private final JsonMapper json = JsonMapper.builder().build();

    private final List<Object> samples = List.of(
            new SupplierRegistered(ID, AT, "SUP-001", "Acme Textiles", "IN"),
            new SupplierApproved(ID, AT, "SUP-001"),
            new SupplierRejected(ID, AT, "SUP-001", "incomplete"),
            new SupplierBanned(ID, AT, "SUP-001", "Trust score below 40", true),
            new SupplierReinstated(ID, AT, "SUP-001", "resolved"),
            new CertificateVerified(ID, AT, ID, "SUP-001", "GOTS", List.of("COTTON", "WOOL"),
                    LocalDate.parse("2026-01-01"), LocalDate.parse("2027-01-01")),
            new CertificateExpired(ID, AT, ID, "SUP-001", "GOTS", LocalDate.parse("2026-12-01")),
            new TrustScoreChanged(ID, AT, "SUP-001", 70, 60, "Certificate GOTS expired",
                    TrustCause.CERTIFICATE_EXPIRED));

    @Test
    void everyExternalizedEventHasASampleThatMapsToAValidEnvelope() throws Exception {
        for (Object event : samples) {
            var node = json.valueToTree(mapper.toEnvelope(event));

            assertThat(ContractSchemas.validate(mapper.typeOf(event), 1, node))
                    .as(event.getClass().getSimpleName())
                    .isEmpty();
        }
    }

    @Test
    void noExternalizedEventIsMissingFromTheSamplesOrTheMapper() throws Exception {
        var scanner = new ClassPathScanningCandidateComponentProvider(false);
        scanner.addIncludeFilter(new AnnotationTypeFilter(Externalized.class));
        Set<String> externalized = scanner.findCandidateComponents("com.ethicalsource.supplier").stream()
                .map(bd -> bd.getBeanClassName())
                .collect(Collectors.toSet());
        Set<String> sampled = samples.stream().map(e -> e.getClass().getName()).collect(Collectors.toSet());

        assertThat(externalized).isNotEmpty().isEqualTo(sampled);
    }
}
