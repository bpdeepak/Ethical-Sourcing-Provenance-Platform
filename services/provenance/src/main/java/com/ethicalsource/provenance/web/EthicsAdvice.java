package com.ethicalsource.provenance.web;

import com.ethicalsource.platform.web.ProblemTypes;
import com.ethicalsource.provenance.ethics.ComplianceViolationException;
import com.ethicalsource.provenance.ethics.SupplierUnavailableException;
import com.ethicalsource.provenance.lineage.TraceTimeoutException;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

// Highest precedence so the platform's catch-all Exception handler does not win.
@Order(Ordered.HIGHEST_PRECEDENCE)
@RestControllerAdvice
class EthicsAdvice {

    @ExceptionHandler(ComplianceViolationException.class)
    ProblemDetail handleViolation(ComplianceViolationException e) {
        var problem = ProblemDetail.forStatusAndDetail(HttpStatus.UNPROCESSABLE_CONTENT, e.getMessage());
        problem.setType(ProblemTypes.of(e.errorType()));
        problem.setProperty("reasons", e.reasons());
        return problem;
    }

    @ExceptionHandler(SupplierUnavailableException.class)
    ResponseEntity<ProblemDetail> handleUnavailable(SupplierUnavailableException e) {
        var problem = ProblemDetail.forStatusAndDetail(HttpStatus.SERVICE_UNAVAILABLE, e.getMessage());
        problem.setType(ProblemTypes.of(e.errorType()));
        return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE).header(HttpHeaders.RETRY_AFTER, "5")
                .body(problem);
    }

    @ExceptionHandler(TraceTimeoutException.class)
    ResponseEntity<ProblemDetail> handleTraceTimeout(TraceTimeoutException e) {
        var problem = ProblemDetail.forStatusAndDetail(HttpStatus.SERVICE_UNAVAILABLE, e.getMessage());
        problem.setType(ProblemTypes.of(e.errorType()));
        return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE).header(HttpHeaders.RETRY_AFTER, "5")
                .body(problem);
    }
}
