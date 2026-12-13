package com.ethicalsource.provenance.ethics;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Duration;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;
import org.springframework.aop.aspectj.annotation.AspectJProxyFactory;

class EthicalCheckAspectTest {

    static class Target {
        final AtomicInteger calls = new AtomicInteger();

        @EthicalCheck
        public void misAnnotated(String notASubject) {
            calls.incrementAndGet();
        }

        @EthicalCheck
        public void annotated(EthicalSubject subject, String hash) {
            calls.incrementAndGet();
        }
    }

    private record Subject() implements EthicalSubject {
        public String actorSupplierId() {
            return "SUP-1";
        }

        public Set<String> materials() {
            return Set.of("COTTON");
        }

        public java.util.UUID siteId() {
            return java.util.UUID.randomUUID();
        }
    }

    private static Target proxy(Target target, SupplierEligibilityClient client) {
        var props = new SupplierClientProperties("http://unused", Duration.ofSeconds(1), Duration.ofSeconds(2),
                Duration.ofSeconds(1));
        var factory = new org.springframework.cloud.circuitbreaker.resilience4j.Resilience4JCircuitBreakerFactory(
                io.github.resilience4j.circuitbreaker.CircuitBreakerRegistry.ofDefaults(),
                io.github.resilience4j.timelimiter.TimeLimiterRegistry.ofDefaults(), null,
                disabledTimeLimiter());
        var proxyFactory = new AspectJProxyFactory(target);
        proxyFactory.setProxyTargetClass(true);
        proxyFactory.addAspect(new EthicalCheckAspect(new EligibilityGate(client, factory, props)));
        return proxyFactory.getProxy();
    }

    private static org.springframework.cloud.circuitbreaker.resilience4j.Resilience4JConfigurationProperties
            disabledTimeLimiter() {
        var p = new org.springframework.cloud.circuitbreaker.resilience4j.Resilience4JConfigurationProperties();
        p.setDisableTimeLimiter(true);
        return p;
    }

    @Test
    void methodWithoutASubjectFailsClosedAndIsNotInvoked() {
        var target = new Target();
        var proxy = proxy(target, (id, m, s) -> {
            throw new AssertionError("supplier must not be called");
        });

        assertThatThrownBy(() -> proxy.misAnnotated("x")).isInstanceOf(IllegalStateException.class);
        assertThat(target.calls).hasValue(0);
    }

    @Test
    void methodWithASubjectRunsAfterTheGateAnswers() {
        var target = new Target();
        var proxy = proxy(target, (id, m, s) -> new Eligibility(id, m, true, "APPROVED", java.util.List.of()));

        proxy.annotated(new Subject(), "hash");

        assertThat(target.calls).hasValue(1);
    }
}
