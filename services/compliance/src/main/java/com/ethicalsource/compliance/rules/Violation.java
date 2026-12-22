package com.ethicalsource.compliance.rules;

import java.time.Instant;
import java.util.Objects;
import java.util.UUID;
import org.jspecify.annotations.Nullable;
import org.springframework.data.annotation.Id;
import org.springframework.data.annotation.Transient;
import org.springframework.data.relational.core.mapping.Table;
import org.springframework.data.domain.Persistable;

/** One rule firing on one source event; immutable once recorded except for the alert it is linked to. */
@Table("rule_violation")
public class Violation implements Persistable<UUID> {

    @Id
    private UUID id;
    private UUID ruleId;
    private long ruleVersion;
    private ParamsJson paramsSnapshot;
    private String supplierId;
    private @Nullable UUID sourceEventId;
    private String dedupeKey;
    private ParamsJson evidence;
    private boolean affectsTrust;
    private Instant occurredAt;

    // Not columns: what the alert raised for this violation needs, known only while the rule is at hand
    @Transient private boolean fresh;
    @Transient private RuleTypeCode ruleType;
    @Transient private Severity severity;
    @Transient private String title;

    @SuppressWarnings("unused") // Spring Data instantiation
    private Violation() {}

    public static Violation record(Rule rule, boolean affectsTrust, RuleHit hit, String title, ParamsJson evidence,
            @Nullable UUID sourceEventId, Instant now) {
        var v = new Violation();
        v.id = UUID.randomUUID();
        v.ruleId = rule.id();
        v.ruleVersion = rule.version();
        v.paramsSnapshot = rule.params();
        v.supplierId = Objects.requireNonNull(hit.supplierId(), "supplierId");
        v.sourceEventId = sourceEventId;
        v.dedupeKey = Objects.requireNonNull(hit.dedupeKey(), "dedupeKey");
        v.evidence = Objects.requireNonNull(evidence, "evidence");
        v.affectsTrust = affectsTrust;
        v.occurredAt = Objects.requireNonNull(now, "now");
        v.fresh = true;
        v.ruleType = rule.type();
        v.severity = rule.severity();
        v.title = Objects.requireNonNull(title, "title");
        return v;
    }

    /** Only the most severe trust-affecting violation of one source event keeps its effect. */
    void withoutTrustEffect() {
        this.affectsTrust = false;
    }

    @Override
    public UUID getId() {
        return id;
    }

    @Override
    public boolean isNew() {
        return fresh;
    }

    public UUID id() {
        return id;
    }

    public UUID ruleId() {
        return ruleId;
    }

    public long ruleVersion() {
        return ruleVersion;
    }

    public ParamsJson paramsSnapshot() {
        return paramsSnapshot;
    }

    public String supplierId() {
        return supplierId;
    }

    public @Nullable UUID sourceEventId() {
        return sourceEventId;
    }

    public String dedupeKey() {
        return dedupeKey;
    }

    public ParamsJson evidence() {
        return evidence;
    }

    public boolean affectsTrust() {
        return affectsTrust;
    }

    public Instant occurredAt() {
        return occurredAt;
    }

    /** Null on a violation loaded from the database: only a freshly recorded one carries it. */
    public RuleTypeCode ruleType() {
        return ruleType;
    }

    public Severity severity() {
        return severity;
    }

    public String title() {
        return title;
    }
}
