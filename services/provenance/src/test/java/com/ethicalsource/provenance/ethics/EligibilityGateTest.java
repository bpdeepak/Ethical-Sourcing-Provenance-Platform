package com.ethicalsource.provenance.ethics;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import io.github.resilience4j.circuitbreaker.CircuitBreakerRegistry;
import io.github.resilience4j.timelimiter.TimeLimiterRegistry;
import java.net.SocketTimeoutException;
import java.time.Duration;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.cloud.circuitbreaker.resilience4j.Resilience4JCircuitBreakerFactory;
import org.springframework.cloud.circuitbreaker.resilience4j.Resilience4JConfigurationProperties;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.ResourceAccessException;

class EligibilityGateTest {

    private static final UUID SITE = UUID.randomUUID();
    private static final SupplierClientProperties PROPS = new SupplierClientProperties("http://unused",
            Duration.ofSeconds(1), Duration.ofSeconds(2), Duration.ofMillis(300));

    private record Subject(String actorSupplierId, Set<String> materials, UUID siteId, String recipientSupplierId)
            implements EthicalSubject {}

    private static Subject subject(String... materials) {
        return new Subject("SUP-1", Set.of(materials), SITE, null);
    }

    private static Eligibility answer(boolean eligible, String... reasons) {
        return new Eligibility("SUP-1", "ANY", eligible, eligible ? "APPROVED" : "SUSPENDED", List.of(reasons));
    }

    private static HttpClientErrorException notFound() {
        return HttpClientErrorException.create(HttpStatus.NOT_FOUND, "Not Found", HttpHeaders.EMPTY, new byte[0],
                null);
    }

    private static EligibilityGate gate(SupplierEligibilityClient client) {
        var props = new Resilience4JConfigurationProperties();
        props.setDisableTimeLimiter(true);
        return new EligibilityGate(client, new Resilience4JCircuitBreakerFactory(CircuitBreakerRegistry.ofDefaults(),
                TimeLimiterRegistry.ofDefaults(), null, props), PROPS);
    }

    @Test
    void mergesReasonsFromEveryFailingMaterial() {
        var gate = gate((id, material, site) -> material.equals("COTTON")
                ? answer(false, "NO_VALID_CERTIFICATE_FOR_MATERIAL") : answer(false, "SITE_NOT_OWNED"));

        assertThatThrownBy(() -> gate.require(subject("COTTON", "LINEN")))
                .isInstanceOfSatisfying(ComplianceViolationException.class, e -> assertThat(e.reasons())
                        .containsExactly("NO_VALID_CERTIFICATE_FOR_MATERIAL", "SITE_NOT_OWNED"));
    }

    @Test
    void decidesOnEligibleNotOnCertificates() {
        gate((id, material, site) -> answer(true)).require(subject("COTTON"));
    }

    @Test
    void ineligibleWithNoReasonsStillCarriesOne() {
        assertThatThrownBy(() -> gate((id, m, s) -> answer(false)).require(subject("COTTON")))
                .isInstanceOfSatisfying(ComplianceViolationException.class,
                        e -> assertThat(e.reasons()).containsExactly("NOT_ELIGIBLE"));
    }

    @Test
    void unknownSupplierIsAViolationNotAnOutage() {
        assertThatThrownBy(() -> gate((id, m, s) -> {
            throw notFound();
        }).require(subject("COTTON")))
                .isInstanceOfSatisfying(ComplianceViolationException.class,
                        e -> assertThat(e.reasons()).containsExactly("UNKNOWN_SUPPLIER"));
    }

    @Test
    void unavailableBeatsIneligible() {
        var gate = gate((id, material, site) -> {
            if (material.equals("LINEN")) {
                throw new ResourceAccessException("timeout", new SocketTimeoutException());
            }
            return answer(false, "SITE_NOT_OWNED");
        });

        assertThatThrownBy(() -> gate.require(subject("COTTON", "LINEN")))
                .isInstanceOf(SupplierUnavailableException.class);
    }

    @Test
    void shipChecksRecipientExistenceOnly() {
        var gate = gate((id, material, site) -> {
            if (id.equals("SUP-GHOST")) {
                throw notFound();
            }
            return id.equals("SUP-BANNED") ? answer(false, "SUPPLIER_BANNED") : answer(true);
        });

        gate.require(new Subject("SUP-1", Set.of("COTTON"), SITE, "SUP-BANNED"));
        assertThatThrownBy(() -> gate.require(new Subject("SUP-1", Set.of("COTTON"), SITE, "SUP-GHOST")))
                .isInstanceOfSatisfying(ComplianceViolationException.class,
                        e -> assertThat(e.reasons()).containsExactly("UNKNOWN_RECIPIENT"));
    }

    @Test
    void recipientLookupIsMadeWithoutSite() {
        var sites = new java.util.concurrent.ConcurrentHashMap<String, UUID>();
        var gate = gate((id, material, site) -> {
            sites.put(id, site == null ? new UUID(0, 0) : site);
            return answer(true);
        });

        gate.require(new Subject("SUP-1", Set.of("COTTON"), SITE, "SUP-2"));

        assertThat(sites).containsEntry("SUP-1", SITE).containsEntry("SUP-2", new UUID(0, 0));
    }

    @Test
    void emptyMaterialsIsAProgrammingErrorNotAPass() {
        var gate = gate((id, m, s) -> answer(true));

        assertThatThrownBy(() -> gate.require(new Subject("SUP-1", Set.of(), SITE, "SUP-2")))
                .isInstanceOf(IllegalStateException.class);
    }

    @Test
    void missingSiteOrActorIsAProgrammingError() {
        var gate = gate((id, m, s) -> answer(true));

        assertThatThrownBy(() -> gate.require(new Subject("SUP-1", Set.of("COTTON"), null, null)))
                .isInstanceOf(IllegalStateException.class);
        assertThatThrownBy(() -> gate.require(new Subject(null, Set.of("COTTON"), SITE, null)))
                .isInstanceOf(IllegalStateException.class);
    }

    @Test
    void callsPastTheGateDeadlineFailClosed() {
        var gate = gate((id, m, s) -> {
            try {
                Thread.sleep(5_000);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                throw new IllegalStateException(e);
            }
            return answer(true);
        });

        assertThatThrownBy(() -> gate.require(subject("COTTON"))).isInstanceOf(SupplierUnavailableException.class);
    }
}
