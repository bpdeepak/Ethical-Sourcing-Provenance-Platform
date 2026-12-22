package com.ethicalsource.supplier.supplier;

/** What moved a trust score, with the facts the policy needs; {@link #cause()} is the stored cause. */
public sealed interface TrustInput permits TrustInput.CertificateExpiredInput, TrustInput.AuditClosedInput,
        TrustInput.RuleViolatedInput {

    TrustCause cause();

    record CertificateExpiredInput() implements TrustInput {
        @Override
        public TrustCause cause() {
            return TrustCause.CERTIFICATE_EXPIRED;
        }
    }

    record AuditClosedInput(String outcome, int minor, int major, int critical) implements TrustInput {
        @Override
        public TrustCause cause() {
            return TrustCause.AUDIT_CLOSED;
        }
    }

    record RuleViolatedInput(String severity, boolean affectsTrust) implements TrustInput {
        @Override
        public TrustCause cause() {
            return TrustCause.RULE_VIOLATED;
        }
    }
}
