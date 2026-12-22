package com.ethicalsource.compliance.audits;

import com.ethicalsource.platform.web.ConflictException;
import com.ethicalsource.platform.web.NotFoundException;
import java.time.Instant;
import java.time.LocalDate;
import java.util.HashSet;
import java.util.Set;
import java.util.UUID;
import org.jspecify.annotations.Nullable;
import org.springframework.data.annotation.Id;
import org.springframework.data.annotation.Version;
import org.springframework.data.relational.core.mapping.MappedCollection;

/** A supplier audit: scheduled by an officer, run by the assigned auditor, closed with an outcome. */
public class Audit {

    static final int MAX_FINDINGS = 50;

    @Id
    private UUID id;
    @Version
    private Long version;
    private String supplierId;
    private @Nullable String siteId;
    private String standard;
    private String scope;
    private String auditorId;
    private LocalDate dueDate;
    private AuditStatus status;
    private @Nullable Outcome outcome;
    private @Nullable String summary;
    @MappedCollection(idColumn = "audit_id")
    private Set<Finding> findings = new HashSet<>();
    private Instant createdAt;
    private Instant updatedAt;

    @SuppressWarnings("unused") // Spring Data instantiation
    private Audit() {}

    public static Audit schedule(UUID id, String supplierId, @Nullable String siteId, String standard, String scope,
            String auditorId, LocalDate dueDate, Instant now) {
        var a = new Audit();
        a.id = id;
        a.supplierId = supplierId;
        a.siteId = siteId;
        a.standard = standard;
        a.scope = scope;
        a.auditorId = auditorId;
        a.dueDate = dueDate;
        a.status = AuditStatus.SCHEDULED;
        a.createdAt = now;
        a.updatedAt = now;
        return a;
    }

    public void start(String byAuditorId, Instant now) {
        requireAssigned(byAuditorId);
        requireStatus("start", AuditStatus.SCHEDULED);
        move(AuditStatus.IN_PROGRESS, now);
    }

    public void addFinding(String byAuditorId, UUID findingId, FindingCategory category, FindingSeverity severity,
            String description, @Nullable String evidence, Instant now) {
        requireAssigned(byAuditorId);
        requireStatus("record a finding on", AuditStatus.IN_PROGRESS);
        if (findings.size() >= MAX_FINDINGS) {
            throw new UnprocessableException("validation-failed", "An audit holds at most " + MAX_FINDINGS + " findings");
        }
        findings.add(new Finding(findingId, category, severity, description, evidence, now));
        updatedAt = now;
    }

    public void removeFinding(String byAuditorId, UUID findingId, Instant now) {
        requireAssigned(byAuditorId);
        requireStatus("remove a finding from", AuditStatus.IN_PROGRESS);
        if (!findings.removeIf(f -> f.id().equals(findingId))) {
            throw new NotFoundException("Finding " + findingId + " not found");
        }
        updatedAt = now;
    }

    public void close(String byAuditorId, Outcome result, String closingSummary, Instant now) {
        requireAssigned(byAuditorId);
        requireStatus("close", AuditStatus.IN_PROGRESS);
        if (result == Outcome.PASSED && count(FindingSeverity.CRITICAL) > 0) {
            throw new UnprocessableException("outcome-not-allowed", "An audit with a critical finding cannot pass");
        }
        this.outcome = result;
        this.summary = closingSummary;
        move(AuditStatus.CLOSED, now);
    }

    public void cancel(String reason, Instant now) {
        requireStatus("cancel", AuditStatus.SCHEDULED, AuditStatus.IN_PROGRESS);
        this.summary = reason;
        move(AuditStatus.CANCELLED, now);
    }

    public int count(FindingSeverity severity) {
        return (int) findings.stream().filter(f -> f.severity() == severity).count();
    }

    // 404 rather than 403 so another auditor cannot probe which audits exist
    private void requireAssigned(String byAuditorId) {
        if (!auditorId.equals(byAuditorId)) {
            throw new NotFoundException("Audit " + id + " not found");
        }
    }

    private void requireStatus(String action, AuditStatus... allowed) {
        for (var s : allowed) {
            if (status == s) {
                return;
            }
        }
        throw new ConflictException("invalid-transition", "Audit is " + status + "; cannot " + action + " it");
    }

    private void move(AuditStatus target, Instant now) {
        this.status = target;
        this.updatedAt = now;
    }

    public UUID id() {
        return id;
    }

    public long version() {
        return version == null ? 0 : version;
    }

    public String supplierId() {
        return supplierId;
    }

    public @Nullable String siteId() {
        return siteId;
    }

    public String standard() {
        return standard;
    }

    public String scope() {
        return scope;
    }

    public String auditorId() {
        return auditorId;
    }

    public LocalDate dueDate() {
        return dueDate;
    }

    public AuditStatus status() {
        return status;
    }

    public @Nullable Outcome outcome() {
        return outcome;
    }

    public @Nullable String summary() {
        return summary;
    }

    public Set<Finding> findings() {
        return findings;
    }
}
