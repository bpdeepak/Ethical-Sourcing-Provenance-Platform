package com.ethicalsource.supplier.trust;

import com.ethicalsource.supplier.supplier.Supplier;
import com.ethicalsource.supplier.supplier.TrustInput;
import com.ethicalsource.supplier.supplier.TrustInput.AuditClosedInput;
import com.ethicalsource.supplier.supplier.TrustInput.CertificateExpiredInput;
import com.ethicalsource.supplier.supplier.TrustInput.RuleViolatedInput;
import org.springframework.stereotype.Component;

/** Maps a trust input to its score delta. */
@Component
public class TrustPolicy {

    public static final int BAN_THRESHOLD = Supplier.BAN_THRESHOLD;

    private static final int AUDIT_PASSED = 5;
    private static final int AUDIT_FAILED = -20;
    private static final int PER_CRITICAL = -10;
    private static final int PER_MAJOR = -5;
    private static final int AUDIT_FAILED_FLOOR = -50;

    public int deltaFor(TrustInput input) {
        return switch (input) {
            case CertificateExpiredInput e -> -10;
            case AuditClosedInput a -> auditDelta(a);
            case RuleViolatedInput r -> ruleDelta(r);
        };
    }

    private static int auditDelta(AuditClosedInput audit) {
        return switch (audit.outcome()) {
            case "PASSED" -> AUDIT_PASSED;
            case "FAILED" -> Math.max(AUDIT_FAILED_FLOOR,
                    AUDIT_FAILED + PER_CRITICAL * audit.critical() + PER_MAJOR * audit.major());
            default -> throw new IllegalArgumentException("Unknown audit outcome " + audit.outcome());
        };
    }

    private static int ruleDelta(RuleViolatedInput rule) {
        if (!rule.affectsTrust()) {
            return 0;
        }
        return switch (rule.severity()) {
            case "LOW" -> -2;
            case "MEDIUM" -> -5;
            case "HIGH" -> -10;
            case "CRITICAL" -> -20;
            default -> throw new IllegalArgumentException("Unknown rule severity " + rule.severity());
        };
    }
}
