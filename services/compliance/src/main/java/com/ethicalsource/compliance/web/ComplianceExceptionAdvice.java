package com.ethicalsource.compliance.web;

import com.ethicalsource.platform.web.ProblemTypes;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

// Highest precedence so the platform's catch-all Exception handler does not win.
@Order(Ordered.HIGHEST_PRECEDENCE)
@RestControllerAdvice
class ComplianceExceptionAdvice {

    @ExceptionHandler(OptimisticLockingFailureException.class)
    ProblemDetail handleConflict() {
        var problem = ProblemDetail.forStatusAndDetail(HttpStatus.CONFLICT,
                "The resource was changed by someone else; reload and retry");
        problem.setType(ProblemTypes.of("concurrent-modification"));
        return problem;
    }
}
