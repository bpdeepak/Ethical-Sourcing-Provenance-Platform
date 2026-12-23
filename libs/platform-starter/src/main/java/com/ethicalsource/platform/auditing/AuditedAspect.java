package com.ethicalsource.platform.auditing;

import com.ethicalsource.platform.security.CurrentUser;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.aspectj.lang.ProceedingJoinPoint;
import org.aspectj.lang.annotation.Around;
import org.aspectj.lang.annotation.Aspect;
import org.aspectj.lang.reflect.MethodSignature;
import org.jspecify.annotations.Nullable;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.context.expression.MethodBasedEvaluationContext;
import org.springframework.core.DefaultParameterNameDiscoverer;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.expression.spel.standard.SpelExpressionParser;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionStatus;
import org.springframework.transaction.support.TransactionTemplate;

// Opens the transaction itself: the transaction advisor runs last, so no aspect can run inside it.
@Aspect
@Order(Ordered.HIGHEST_PRECEDENCE + 2) // after @EthicalCheck (+1), whose HTTP call must not hold a connection
class AuditedAspect {

    private static final String SYSTEM = "system";

    private final SpelExpressionParser expressions = new SpelExpressionParser();
    private final DefaultParameterNameDiscoverer parameterNames = new DefaultParameterNameDiscoverer();
    private final TransactionTemplate transaction;
    private final ApplicationEventPublisher events;

    AuditedAspect(PlatformTransactionManager transactions, ApplicationEventPublisher events) {
        this.transaction = new TransactionTemplate(transactions);
        this.events = events;
    }

    @Around("@annotation(audited)")
    @Nullable Object record(ProceedingJoinPoint joinPoint, Audited audited) throws Throwable {
        var outcome = transaction.execute(status -> proceedAndPublish(joinPoint, audited, status));
        if (outcome.checked() != null) {
            throw outcome.checked();
        }
        return outcome.result();
    }

    private Outcome proceedAndPublish(ProceedingJoinPoint joinPoint, Audited audited, TransactionStatus status) {
        Object result;
        try {
            result = joinPoint.proceed();
        } catch (RuntimeException | Error e) {
            throw e;
        } catch (Throwable e) {
            status.setRollbackOnly();
            return new Outcome(null, e); // TransactionTemplate would wrap a checked exception
        }
        events.publishEvent(event(audited, subjectId(joinPoint, audited, result)));
        return new Outcome(result, null);
    }

    private String subjectId(ProceedingJoinPoint joinPoint, Audited audited, @Nullable Object result) {
        var method = ((MethodSignature) joinPoint.getSignature()).getMethod();
        var context = new MethodBasedEvaluationContext(null, method, joinPoint.getArgs(), parameterNames);
        context.setVariable("result", result);
        Object subjectId = expressions.parseExpression(audited.subjectId()).getValue(context);
        if (subjectId == null) {
            throw new IllegalStateException(
                    "@Audited " + audited.action() + ": " + audited.subjectId() + " gave no subject id");
        }
        return subjectId.toString();
    }

    private static ActionRecorded event(Audited audited, String subjectId) {
        var user = CurrentUser.signedIn();
        if (user.isPresent() && user.get().userId() == null) {
            throw new IllegalStateException("@Audited " + audited.action() + ": the signed-in user has no id");
        }
        return new ActionRecorded(UUID.randomUUID(), Instant.now(),
                user.map(CurrentUser::userId).orElse(SYSTEM),
                user.map(u -> u.roles().stream().map(Enum::name).sorted().toList()).orElse(List.of()),
                user.map(CurrentUser::supplierId).orElse(null),
                audited.action(), audited.subjectType(), subjectId);
    }

    private record Outcome(@Nullable Object result, @Nullable Throwable checked) {}
}
