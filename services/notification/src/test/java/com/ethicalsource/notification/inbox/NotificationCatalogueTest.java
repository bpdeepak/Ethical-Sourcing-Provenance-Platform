package com.ethicalsource.notification.inbox;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.ethicalsource.platform.events.EnvelopeParser;
import com.ethicalsource.platform.events.IncomingEvent;
import com.ethicalsource.platform.events.PoisonEventException;
import java.time.Instant;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class NotificationCatalogueTest {

    private static final String SUP = "SUP-001";
    private static final String ID = "11111111-1111-4111-8111-111111111111";
    private static final String AUDITOR = "22222222-2222-4222-8222-222222222222";
    private static final Instant AT = Instant.parse("2026-12-01T10:00:00Z");

    @Test
    void alertRaisedTellsOfficersWithItsSeverity() {
        var event = event("compliance.AlertRaised", """
                {"alertId":"%s","ruleId":"%s","ruleType":"YIELD_EXCEEDED","supplierId":"SUP-001",
                 "severity":"HIGH","title":"Output exceeds expected yield on transform","violationId":"%s"}"""
                .formatted(ID, ID, ID));

        assertThat(NotificationCatalogue.from(event)).containsExactly(new NewNotification(event.eventId(),
                Audience.officers(), NotificationKind.ALERT_RAISED, "HIGH",
                "Output exceeds expected yield on transform", "High severity alert for supplier SUP-001.",
                "ALERT", ID, SUP, AT));
    }

    @Test
    void auditScheduledTellsTheAuditorAndTheSupplier() {
        var event = event("compliance.AuditScheduled", """
                {"auditId":"%s","supplierId":"SUP-001","siteId":null,"standard":"SA8000",
                 "auditorId":"%s","dueDate":"2027-01-15"}""".formatted(ID, AUDITOR));

        assertThat(NotificationCatalogue.from(event)).containsExactly(
                new NewNotification(event.eventId(), Audience.user(AUDITOR), NotificationKind.AUDIT_ASSIGNED, null,
                        "Audit assigned to you", "SA8000 audit of supplier SUP-001, due 2027-01-15.",
                        "AUDIT", ID, SUP, AT),
                new NewNotification(event.eventId(), Audience.supplier(SUP), NotificationKind.AUDIT_SCHEDULED, null,
                        "Audit scheduled", "SA8000 audit of your company, due 2027-01-15.",
                        "AUDIT", ID, SUP, AT));
    }

    @Test
    void auditClosedTellsTheSupplierOutcomeAndFindingCounts() {
        var event = event("compliance.AuditClosed", """
                {"auditId":"%s","supplierId":"SUP-001","standard":"SA8000","outcome":"FAILED",
                 "findings":{"minor":2,"major":1,"critical":3}}""".formatted(ID));

        assertThat(NotificationCatalogue.from(event)).containsExactly(new NewNotification(event.eventId(),
                Audience.supplier(SUP), NotificationKind.AUDIT_CLOSED, null, "Audit failed",
                "Your SA8000 audit is closed. Findings: 3 critical, 1 major, 2 minor.", "AUDIT", ID, SUP, AT));
    }

    @Test
    void supplierBannedTellsTheSupplierTheReason() {
        var reason = "x".repeat(10_000);
        var event = event("supplier.SupplierBanned",
                "{\"supplierId\":\"SUP-001\",\"reason\":\"%s\",\"automatic\":false}".formatted(reason));

        assertThat(NotificationCatalogue.from(event)).containsExactly(new NewNotification(event.eventId(),
                Audience.supplier(SUP), NotificationKind.SUPPLIER_BANNED, null, "Your company has been banned",
                "Reason: " + reason, "SUPPLIER", SUP, SUP, AT));
    }

    @Test
    void expiringCertificateTellsTheSupplierFromTheEvidence() {
        var event = violation("CERTIFICATE_EXPIRING",
                "{\"certificateId\":\"%s\",\"standard\":\"SA8000\",\"validTo\":\"2027-01-15\",\"withinDays\":30}"
                        .formatted(ID));

        assertThat(NotificationCatalogue.from(event)).containsExactly(new NewNotification(event.eventId(),
                Audience.supplier(SUP), NotificationKind.CERTIFICATE_EXPIRING, null, "SA8000 certificate expiring",
                "Your SA8000 certificate expires on 2027-01-15.", "CERTIFICATE", ID, SUP, AT));
    }

    @Test
    void expiringCertificateWithoutEvidenceIsPoison() {
        var event = violation("CERTIFICATE_EXPIRING", "{\"standard\":\"SA8000\"}");

        assertThatThrownBy(() -> NotificationCatalogue.from(event)).isInstanceOf(PoisonEventException.class);
    }

    @Test
    void otherViolationsTellNobody() {
        assertThat(NotificationCatalogue.from(violation("YIELD_EXCEEDED", "{}"))).isEmpty();
    }

    @Test
    void otherKnownTypesTellNobody() {
        var event = event("supplier.SupplierRegistered",
                "{\"supplierId\":\"SUP-001\",\"name\":\"Acme\",\"country\":\"IN\"}");

        assertThat(NotificationCatalogue.from(event)).isEmpty();
    }

    private static IncomingEvent violation(String ruleType, String evidence) {
        return event("compliance.RuleViolated", """
                {"violationId":"%s","ruleId":"%s","ruleType":"%s","supplierId":"SUP-001","severity":"LOW",
                 "affectsTrust":false,"sourceEventId":null,"evidence":%s}""".formatted(ID, ID, ruleType, evidence));
    }

    // Through the parser, so a payload that breaks its contract fails the test
    private static IncomingEvent event(String type, String payload) {
        return EnvelopeParser.parse("""
                {"eventId":"%s","type":"%s","version":1,"occurredAt":"%s","producer":"test",
                 "subject":"SUP-001","payload":%s}""".formatted(UUID.randomUUID(), type, AT, payload));
    }
}
