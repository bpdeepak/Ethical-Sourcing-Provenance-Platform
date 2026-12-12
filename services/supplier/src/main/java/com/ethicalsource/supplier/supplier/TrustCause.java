package com.ethicalsource.supplier.supplier;

/** Why a trust score moved; lives with the aggregate so the trust module depends on supplier, not the reverse. */
public enum TrustCause {
    CERTIFICATE_EXPIRED,
    AUDIT_CLOSED,
    RULE_VIOLATED
}
