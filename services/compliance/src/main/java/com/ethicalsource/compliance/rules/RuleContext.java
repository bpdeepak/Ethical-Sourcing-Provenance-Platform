package com.ethicalsource.compliance.rules;

import com.ethicalsource.compliance.views.CertificateView;
import com.ethicalsource.platform.events.IncomingEvent;
import java.time.LocalDate;

/** The input a rule type is evaluated against; each variant is one trigger. */
public sealed interface RuleContext {

    record LedgerTransform(IncomingEvent event) implements RuleContext {}

    record TrustChanged(String supplierId, int previous, int now) implements RuleContext {}

    record Banned(String supplierId, String reason) implements RuleContext {}

    record CertificateScan(CertificateView cert, LocalDate today) implements RuleContext {}
}
