package com.ethicalsource.provenance.ethics;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.TreeSet;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CancellationException;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.cloud.client.circuitbreaker.CircuitBreaker;
import org.springframework.cloud.client.circuitbreaker.CircuitBreakerFactory;
import org.springframework.security.oauth2.client.ClientAuthorizationException;
import org.springframework.stereotype.Component;
import org.springframework.web.client.HttpClientErrorException;

/** Asks supplier whether a write is allowed; anything but a clear answer is "unavailable" (fail closed). */
@Component
public class EligibilityGate {

    static final String UNKNOWN_SUPPLIER = "UNKNOWN_SUPPLIER";
    static final String UNKNOWN_RECIPIENT = "UNKNOWN_RECIPIENT";
    private static final Logger log = LoggerFactory.getLogger(EligibilityGate.class);

    private final SupplierEligibilityClient client;
    private final CircuitBreakerFactory<?, ?> breakers;
    private final Duration deadline;

    EligibilityGate(SupplierEligibilityClient client, CircuitBreakerFactory<?, ?> breakers,
            SupplierClientProperties props) {
        this.client = client;
        this.breakers = breakers;
        this.deadline = props.gateTimeout();
    }

    private sealed interface Lookup {
        record Found(Eligibility eligibility) implements Lookup {}

        record Unknown() implements Lookup {}

        record Failed() implements Lookup {}
    }

    private record Outcome(boolean failed, List<String> reasons) {
        static final Outcome FAILED = new Outcome(true, List.of());

        static Outcome rejected(List<String> reasons) {
            return new Outcome(false, reasons);
        }
    }

    /** Returns normally when every call says eligible; throws 422 on any rejection, 503 if any call failed. */
    public void require(EthicalSubject subject) {
        // A subject that names nothing to check must not pass by default.
        if (subject.actorSupplierId() == null || subject.siteId() == null || subject.materials().isEmpty()) {
            throw new IllegalStateException("EthicalSubject needs an actor, a site and at least one material: "
                    + subject);
        }
        CircuitBreaker breaker = breakers.create("supplier");
        List<String> materials = new TreeSet<>(subject.materials()).stream().toList();
        String recipient = subject.recipientSupplierId();

        List<Callable<Outcome>> tasks = new ArrayList<>();
        for (String material : materials) {
            tasks.add(() -> actorOutcome(breaker, subject.actorSupplierId(), material, subject.siteId()));
        }
        if (recipient != null) {
            tasks.add(() -> recipientOutcome(breaker, recipient, materials.getFirst()));
        }

        var reasons = new TreeSet<String>();
        boolean unavailable = false;
        try (var executor = Executors.newVirtualThreadPerTaskExecutor()) {
            for (Future<Outcome> f : executor.invokeAll(tasks, deadline.toNanos(), TimeUnit.NANOSECONDS)) {
                try {
                    Outcome outcome = f.get();
                    unavailable |= outcome.failed();
                    reasons.addAll(outcome.reasons());
                } catch (ExecutionException e) {
                    log.warn("Eligibility check failed unexpectedly", e.getCause());
                    unavailable = true;
                } catch (CancellationException e) {
                    log.warn("Eligibility check exceeded the {} gate deadline", deadline);
                    unavailable = true;
                }
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new SupplierUnavailableException();
        }
        // Unavailable beats ineligible, whatever order the calls finished in.
        if (unavailable) {
            throw new SupplierUnavailableException();
        }
        if (!reasons.isEmpty()) {
            throw new ComplianceViolationException(List.copyOf(reasons));
        }
    }

    private Outcome actorOutcome(CircuitBreaker breaker, String supplierId, String material, @Nullable UUID site) {
        return switch (lookup(breaker, supplierId, material, site)) {
            case Lookup.Failed f -> Outcome.FAILED;
            case Lookup.Unknown u -> Outcome.rejected(List.of(UNKNOWN_SUPPLIER));
            case Lookup.Found f -> f.eligibility().eligible() ? Outcome.rejected(List.of())
                    : Outcome.rejected(reasonsOf(f.eligibility()));
        };
    }

    // Only existence matters for a recipient; its eligibility is checked when it receives.
    private Outcome recipientOutcome(CircuitBreaker breaker, String recipient, String material) {
        return switch (lookup(breaker, recipient, material, null)) {
            case Lookup.Failed f -> Outcome.FAILED;
            case Lookup.Unknown u -> Outcome.rejected(List.of(UNKNOWN_RECIPIENT));
            case Lookup.Found f -> Outcome.rejected(List.of());
        };
    }

    private static List<String> reasonsOf(Eligibility e) {
        return e.reasons().isEmpty() ? List.of("NOT_ELIGIBLE") : e.reasons();
    }

    private Lookup lookup(CircuitBreaker breaker, String supplierId, String material, @Nullable UUID site) {
        return breaker.run(() -> {
            try {
                return new Lookup.Found(client.check(supplierId, material, site));
            } catch (HttpClientErrorException.NotFound e) {
                return new Lookup.Unknown();
            }
        }, failure -> {
            logFailure(supplierId, failure);
            return new Lookup.Failed();
        });
    }

    private static void logFailure(String supplierId, Throwable failure) {
        if (failure instanceof HttpClientErrorException || failure instanceof ClientAuthorizationException) {
            log.error("Supplier eligibility call for {} was rejected (client or token configuration?): {}",
                    supplierId, failure.toString());
        } else {
            log.warn("Supplier eligibility call for {} failed: {}", supplierId, failure.toString());
        }
    }
}
