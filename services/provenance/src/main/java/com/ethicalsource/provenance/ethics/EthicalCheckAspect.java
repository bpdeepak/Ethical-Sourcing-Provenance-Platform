package com.ethicalsource.provenance.ethics;

import org.aspectj.lang.annotation.Aspect;
import org.aspectj.lang.annotation.Before;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;

// Outside the transaction advisor so no connection is held during the HTTP call; +1 because
// ExposeInvocationInterceptor owns HIGHEST_PRECEDENCE and argument binding needs it to run first.
@Aspect
@Order(Ordered.HIGHEST_PRECEDENCE + 1)
@Component
class EthicalCheckAspect {

    private final EligibilityGate gate;

    EthicalCheckAspect(EligibilityGate gate) {
        this.gate = gate;
    }

    // The first argument is the subject; EthicalCheckPlacementTest guards that every annotated method follows it.
    @Before("@annotation(com.ethicalsource.provenance.ethics.EthicalCheck) && args(subject, ..)")
    void check(EthicalSubject subject) {
        gate.require(subject);
    }
}
