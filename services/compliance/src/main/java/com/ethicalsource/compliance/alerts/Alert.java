package com.ethicalsource.compliance.alerts;

import com.ethicalsource.compliance.rules.Severity;
import com.ethicalsource.platform.web.ConflictException;
import java.time.Instant;
import java.util.Objects;
import java.util.UUID;
import org.jspecify.annotations.Nullable;
import org.springframework.data.annotation.Id;
import org.springframework.data.annotation.Version;

/** An officer-facing notice that a rule fired; the first violation raised it, later ones link to it. */
public class Alert {

    @Id
    private UUID id;
    @Version
    private Long version;
    private UUID ruleId;
    private UUID violationId;
    private String supplierId;
    private Severity severity;
    private String title;
    private String dedupeKey;
    private AlertStatus status;
    private @Nullable String note;
    private Instant raisedAt;
    private Instant updatedAt;
    private @Nullable String updatedBy;

    @SuppressWarnings("unused") // Spring Data instantiation
    private Alert() {}

    static Alert open(UUID id, UUID ruleId, UUID violationId, String supplierId, Severity severity, String title,
            String dedupeKey, Instant now) {
        var a = new Alert();
        a.id = id;
        a.ruleId = ruleId;
        a.violationId = violationId;
        a.supplierId = supplierId;
        a.severity = severity;
        a.title = title;
        a.dedupeKey = dedupeKey;
        a.status = AlertStatus.OPEN;
        a.raisedAt = now;
        a.updatedAt = now;
        return a;
    }

    public void acknowledge(String userId, @Nullable String note, Instant now) {
        requireStatus(AlertStatus.ACKNOWLEDGED, AlertStatus.OPEN);
        move(AlertStatus.ACKNOWLEDGED, userId, note, now);
    }

    public void resolve(String userId, String note, Instant now) {
        requireStatus(AlertStatus.RESOLVED, AlertStatus.OPEN, AlertStatus.ACKNOWLEDGED);
        move(AlertStatus.RESOLVED, userId, note, now);
    }

    public void dismiss(String userId, String note, Instant now) {
        requireStatus(AlertStatus.DISMISSED, AlertStatus.OPEN, AlertStatus.ACKNOWLEDGED);
        move(AlertStatus.DISMISSED, userId, note, now);
    }

    private void requireStatus(AlertStatus target, AlertStatus... allowedFrom) {
        for (var from : allowedFrom) {
            if (status == from) {
                return;
            }
        }
        throw new ConflictException("invalid-transition", "Alert is " + status + "; cannot move it to " + target);
    }

    private void move(AlertStatus target, String userId, @Nullable String note, Instant now) {
        this.status = target;
        this.updatedBy = Objects.requireNonNull(userId, "userId");
        this.updatedAt = Objects.requireNonNull(now, "now");
        if (note != null) {
            this.note = note;
        }
    }

    public UUID id() {
        return id;
    }

    public long version() {
        return version == null ? 0 : version;
    }

    public UUID ruleId() {
        return ruleId;
    }

    public UUID violationId() {
        return violationId;
    }

    public String supplierId() {
        return supplierId;
    }

    public Severity severity() {
        return severity;
    }

    public String title() {
        return title;
    }

    public String dedupeKey() {
        return dedupeKey;
    }

    public AlertStatus status() {
        return status;
    }

    public @Nullable String note() {
        return note;
    }

    public Instant raisedAt() {
        return raisedAt;
    }

    public Instant updatedAt() {
        return updatedAt;
    }

    public @Nullable String updatedBy() {
        return updatedBy;
    }
}
