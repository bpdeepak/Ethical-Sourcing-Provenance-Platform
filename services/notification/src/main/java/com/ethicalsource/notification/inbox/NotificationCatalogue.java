package com.ethicalsource.notification.inbox;

import com.ethicalsource.contracts.EventTypes;
import com.ethicalsource.platform.events.IncomingEvent;
import com.ethicalsource.platform.events.PoisonEventException;
import java.util.List;
import java.util.Locale;
import org.jspecify.annotations.Nullable;
import tools.jackson.databind.JsonNode;

/** Who is told what, and in which words. */
final class NotificationCatalogue {

    private NotificationCatalogue() {}

    static List<NewNotification> from(IncomingEvent event) {
        JsonNode p = event.payload();
        return switch (event.type()) {
            case EventTypes.ALERT_RAISED -> alertRaised(event, p);
            case EventTypes.AUDIT_SCHEDULED -> auditScheduled(event, p);
            case EventTypes.AUDIT_CLOSED -> auditClosed(event, p);
            case EventTypes.SUPPLIER_BANNED -> supplierBanned(event, p);
            case EventTypes.RULE_VIOLATED -> ruleViolated(event, p);
            default -> List.of();
        };
    }

    private static List<NewNotification> alertRaised(IncomingEvent event, JsonNode p) {
        String severity = text(p, "severity");
        String level = severity.charAt(0) + severity.substring(1).toLowerCase(Locale.ROOT);
        return List.of(notification(event, p, Audience.officers(), NotificationKind.ALERT_RAISED, severity,
                text(p, "title"), level + " severity alert for supplier " + text(p, "supplierId") + ".",
                "ALERT", text(p, "alertId")));
    }

    private static List<NewNotification> auditScheduled(IncomingEvent event, JsonNode p) {
        String standard = text(p, "standard");
        String due = text(p, "dueDate");
        String auditId = text(p, "auditId");
        String supplierId = text(p, "supplierId");
        return List.of(
                notification(event, p, Audience.user(text(p, "auditorId")), NotificationKind.AUDIT_ASSIGNED, null,
                        "Audit assigned to you", standard + " audit of supplier " + supplierId + ", due " + due + ".",
                        "AUDIT", auditId),
                notification(event, p, Audience.supplier(supplierId), NotificationKind.AUDIT_SCHEDULED, null,
                        "Audit scheduled", standard + " audit of your company, due " + due + ".", "AUDIT", auditId));
    }

    private static List<NewNotification> auditClosed(IncomingEvent event, JsonNode p) {
        JsonNode findings = p.get("findings");
        String body = "Your %s audit is closed. Findings: %d critical, %d major, %d minor.".formatted(
                text(p, "standard"), findings.get("critical").asInt(), findings.get("major").asInt(),
                findings.get("minor").asInt());
        return List.of(notification(event, p, Audience.supplier(text(p, "supplierId")), NotificationKind.AUDIT_CLOSED,
                null, "Audit " + text(p, "outcome").toLowerCase(Locale.ROOT), body, "AUDIT", text(p, "auditId")));
    }

    private static List<NewNotification> supplierBanned(IncomingEvent event, JsonNode p) {
        String supplierId = text(p, "supplierId");
        return List.of(notification(event, p, Audience.supplier(supplierId), NotificationKind.SUPPLIER_BANNED, null,
                "Your company has been banned", "Reason: " + text(p, "reason"), "SUPPLIER", supplierId));
    }

    private static List<NewNotification> ruleViolated(IncomingEvent event, JsonNode p) {
        if (!"CERTIFICATE_EXPIRING".equals(text(p, "ruleType"))) {
            return List.of();
        }
        JsonNode evidence = p.get("evidence");
        String standard = text(evidence, "standard");
        return List.of(notification(event, p, Audience.supplier(text(p, "supplierId")),
                NotificationKind.CERTIFICATE_EXPIRING, null, standard + " certificate expiring",
                "Your " + standard + " certificate expires on " + text(evidence, "validTo") + ".",
                "CERTIFICATE", text(evidence, "certificateId")));
    }

    private static NewNotification notification(IncomingEvent event, JsonNode payload, Audience audience,
            NotificationKind kind, @Nullable String severity, String title, String body, String subjectType,
            String subjectId) {
        return new NewNotification(event.eventId(), audience, kind, severity, title, body, subjectType, subjectId,
                text(payload, "supplierId"), event.occurredAt());
    }

    // The contract leaves evidence open, so it is checked here
    private static String text(JsonNode node, String name) {
        JsonNode value = node.get(name);
        if (value == null || !value.isString()) {
            throw new PoisonEventException("Payload field " + name + " is missing or not a string");
        }
        return value.asString();
    }
}
