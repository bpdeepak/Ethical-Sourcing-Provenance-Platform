package com.ethicalsource.provenance.ethics;

import com.ethicalsource.platform.web.PlatformException;
import java.util.List;
import org.springframework.http.HttpStatus;

/** The supplier service says the actor may not write; reasons are copied from its answer. */
public class ComplianceViolationException extends PlatformException {

    private final List<String> reasons;

    public ComplianceViolationException(List<String> reasons) {
        super(HttpStatus.UNPROCESSABLE_CONTENT, "compliance-violation", "Not eligible: " + String.join(", ", reasons));
        this.reasons = List.copyOf(reasons);
    }

    public List<String> reasons() {
        return reasons;
    }
}
