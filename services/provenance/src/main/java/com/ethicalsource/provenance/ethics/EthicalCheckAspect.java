package com.ethicalsource.provenance.ethics;

import java.util.Arrays;
import org.aspectj.lang.JoinPoint;
import org.aspectj.lang.annotation.Aspect;
import org.aspectj.lang.annotation.Before;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;

// Outside the transaction advisor so no connection is held during the HTTP call; +1 because
// ExposeInvocationInterceptor owns HIGHEST_PRECEDENCE and JoinPoint access needs it to run first.
@Aspect
@Order(Ordered.HIGHEST_PRECEDENCE + 1)
@Component
class EthicalCheckAspect {

    private final EligibilityGate gate;

    EthicalCheckAspect(EligibilityGate gate) {
        this.gate = gate;
    }

    @Before("@annotation(com.ethicalsource.provenance.ethics.EthicalCheck)")
    void check(JoinPoint joinPoint) {
        var subjects = Arrays.stream(joinPoint.getArgs()).filter(EthicalSubject.class::isInstance)
                .map(EthicalSubject.class::cast).toList();
        if (subjects.size() != 1) {
            throw new IllegalStateException(joinPoint.getSignature() + " needs exactly one EthicalSubject argument");
        }
        gate.require(subjects.getFirst());
    }
}
