package com.ethicalsource.contracts;

public final class EventTypes {

    public static final String SUPPLIER_REGISTERED = "supplier.SupplierRegistered";
    public static final String SUPPLIER_APPROVED = "supplier.SupplierApproved";
    public static final String SUPPLIER_REJECTED = "supplier.SupplierRejected";
    public static final String SUPPLIER_BANNED = "supplier.SupplierBanned";
    public static final String SUPPLIER_REINSTATED = "supplier.SupplierReinstated";
    public static final String TRUST_SCORE_CHANGED = "supplier.TrustScoreChanged";
    public static final String CERTIFICATE_VERIFIED = "supplier.CertificateVerified";
    public static final String CERTIFICATE_EXPIRED = "supplier.CertificateExpired";

    public static final String LEDGER_EVENT_RECORDED = "provenance.LedgerEventRecorded";

    public static final String AUDIT_SCHEDULED = "compliance.AuditScheduled";
    public static final String AUDIT_CLOSED = "compliance.AuditClosed";
    public static final String RULE_VIOLATED = "compliance.RuleViolated";
    public static final String ALERT_RAISED = "compliance.AlertRaised";

    public static final String ACTION_RECORDED = "actions.ActionRecorded";

    private EventTypes() {}
}
