package com.ethicalsource.compliance.directory.web;

import com.ethicalsource.compliance.directory.DirectoryUnavailableException;
import com.ethicalsource.platform.web.ProblemTypes;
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
class DirectoryAdvice {

    @ExceptionHandler(DirectoryUnavailableException.class)
    ResponseEntity<ProblemDetail> handleUnavailable(DirectoryUnavailableException e) {
        var problem = ProblemDetail.forStatusAndDetail(HttpStatus.SERVICE_UNAVAILABLE, e.getMessage());
        problem.setType(ProblemTypes.of(e.errorType()));
        return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE).header(HttpHeaders.RETRY_AFTER, "5")
                .body(problem);
    }
}
