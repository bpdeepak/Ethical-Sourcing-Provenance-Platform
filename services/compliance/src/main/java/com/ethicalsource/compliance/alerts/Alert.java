package com.ethicalsource.compliance.alerts;

import com.ethicalsource.compliance.rules.Severity;
import java.time.Instant;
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
