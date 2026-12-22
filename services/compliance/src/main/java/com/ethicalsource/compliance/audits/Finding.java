package com.ethicalsource.compliance.audits;

import java.time.Instant;
import java.util.UUID;
import org.jspecify.annotations.Nullable;
import org.springframework.data.annotation.Id;

public class Finding {

    @Id
    private UUID id;
    private FindingCategory category;
    private FindingSeverity severity;
    private String description;
    private @Nullable String evidence;
    private Instant recordedAt;

    @SuppressWarnings("unused") // Spring Data instantiation
    private Finding() {}

    Finding(UUID id, FindingCategory category, FindingSeverity severity, String description,
            @Nullable String evidence, Instant recordedAt) {
        this.id = id;
        this.category = category;
        this.severity = severity;
        this.description = description;
        this.evidence = evidence;
        this.recordedAt = recordedAt;
    }

    public UUID id() {
        return id;
    }

    public FindingCategory category() {
        return category;
    }

    public FindingSeverity severity() {
        return severity;
    }

    public String description() {
        return description;
    }

    public @Nullable String evidence() {
        return evidence;
    }

    public Instant recordedAt() {
        return recordedAt;
    }
}
