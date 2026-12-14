package com.ethicalsource.compliance.rules;

import java.time.Instant;
import java.util.Objects;
import java.util.UUID;
import org.springframework.data.annotation.Id;
import org.springframework.data.annotation.Version;

/** An officer-configured instance of a rule type. */
public class Rule {

    @Id
    private UUID id;
    @Version
    private Long version;
    private RuleTypeCode type;
    private String name;
    private Severity severity;
    private ParamsJson params;
    private boolean enabled;
    private Instant createdAt;
    private Instant updatedAt;

    @SuppressWarnings("unused") // Spring Data instantiation
    private Rule() {}

    public static Rule create(UUID id, RuleTypeCode type, String name, Severity severity, ParamsJson params,
            Instant now) {
        var r = new Rule();
        r.id = Objects.requireNonNull(id, "id");
        r.type = Objects.requireNonNull(type, "type");
        r.name = Objects.requireNonNull(name, "name");
        r.severity = Objects.requireNonNull(severity, "severity");
        r.params = Objects.requireNonNull(params, "params");
        r.enabled = true;
        r.createdAt = Objects.requireNonNull(now, "now");
        r.updatedAt = now;
        return r;
    }

    /** Adopts the version the client saw so a concurrent change makes the save fail instead of being overwritten. */
    public void update(String name, Severity severity, ParamsJson params, boolean enabled, long expectedVersion,
            Instant now) {
        this.name = Objects.requireNonNull(name, "name");
        this.severity = Objects.requireNonNull(severity, "severity");
        this.params = Objects.requireNonNull(params, "params");
        this.enabled = enabled;
        this.version = expectedVersion;
        this.updatedAt = Objects.requireNonNull(now, "now");
    }

    public UUID id() {
        return id;
    }

    public long version() {
        return version == null ? 0 : version;
    }

    public RuleTypeCode type() {
        return type;
    }

    public String name() {
        return name;
    }

    public Severity severity() {
        return severity;
    }

    public ParamsJson params() {
        return params;
    }

    public boolean enabled() {
        return enabled;
    }

    public Instant createdAt() {
        return createdAt;
    }

    public Instant updatedAt() {
        return updatedAt;
    }
}
