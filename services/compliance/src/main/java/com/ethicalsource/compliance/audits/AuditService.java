package com.ethicalsource.compliance.audits;

import com.ethicalsource.compliance.audits.AuditQueries.AuditRow;
import com.ethicalsource.compliance.audits.events.AuditClosed;
import com.ethicalsource.compliance.audits.events.AuditScheduled;
import com.ethicalsource.compliance.directory.AuditorDirectory;
import com.ethicalsource.compliance.views.ViewQueries;
import com.ethicalsource.platform.auditing.Audited;
import com.ethicalsource.platform.security.CurrentUser;
import com.ethicalsource.platform.security.Role;
import com.ethicalsource.platform.web.NotFoundException;
import java.time.Clock;
import java.time.LocalDate;
import java.util.Comparator;
import java.util.List;
import java.util.UUID;
import java.util.function.Consumer;
import org.jspecify.annotations.Nullable;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.data.domain.Page;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class AuditService {

    /** An audit row with its findings, or null findings when the viewer may not see them yet. */
    public record AuditView(AuditRow audit, @Nullable List<Finding> findings) {}

    public record Schedule(String supplierId, @Nullable String siteId, String standard, String scope,
            String auditorId, LocalDate dueDate) {}

    public record NewFinding(FindingCategory category, FindingSeverity severity, String description,
            @Nullable String evidence) {}

    private final AuditRepository audits;
    private final AuditQueries queries;
    private final ViewQueries views;
    private final AuditorDirectory directory;
    private final ApplicationEventPublisher publisher;
    private final Clock clock;

    AuditService(AuditRepository audits, AuditQueries queries, ViewQueries views, AuditorDirectory directory,
            ApplicationEventPublisher publisher, Clock clock) {
        this.audits = audits;
        this.queries = queries;
        this.views = views;
        this.directory = directory;
        this.publisher = publisher;
        this.clock = clock;
    }

    @Transactional
    @Audited(action = "audit.schedule", subjectType = "AUDIT", subjectId = "#result.audit.id")
    public AuditView schedule(Schedule request) {
        views.supplier(request.supplierId()).filter(s -> !"REJECTED".equals(s.status()))
                .orElseThrow(() -> new UnprocessableException("unknown-supplier",
                        "Supplier " + request.supplierId() + " is unknown or rejected"));
        directory.require(request.auditorId());
        if (request.dueDate().isBefore(LocalDate.now(clock))) {
            throw new UnprocessableException("validation-failed", "dueDate must be today or later");
        }
        var now = clock.instant();
        var audit = audits.save(Audit.schedule(UUID.randomUUID(), request.supplierId(), request.siteId(),
                request.standard(), request.scope(), request.auditorId(), request.dueDate(), now));
        publisher.publishEvent(new AuditScheduled(UUID.randomUUID(), now, audit.id(), audit.supplierId(),
                audit.siteId(), audit.standard(), audit.auditorId(), audit.dueDate()));
        return view(audit, true);
    }

    @Transactional(readOnly = true)
    public Page<AuditRow> list(CurrentUser user, @Nullable AuditStatus status, @Nullable String supplierId, int page,
            int size) {
        String scopeSupplier = null;
        String scopeAuditor = null;
        if (!user.has(Role.OFFICER)) {
            if (user.has(Role.AUDITOR)) {
                scopeAuditor = user.userId();
            } else {
                // a supplier without the claim matches nothing
                scopeSupplier = user.supplierId() == null ? "" : user.supplierId();
            }
        }
        return queries.list(status, supplierId, scopeSupplier, scopeAuditor, page, size);
    }

    @Transactional(readOnly = true)
    public AuditView get(UUID id, CurrentUser user) {
        var audit = visible(id, user);
        return view(audit, user.has(Role.OFFICER) || isAssigned(audit, user) || audit.status() == AuditStatus.CLOSED);
    }

    @Transactional
    @Audited(action = "audit.start", subjectType = "AUDIT", subjectId = "#id")
    public AuditView start(UUID id, CurrentUser user) {
        return act(id, user, a -> a.start(user.userId(), clock.instant()));
    }

    @Transactional
    @Audited(action = "audit.add-finding", subjectType = "AUDIT", subjectId = "#id")
    public AuditView addFinding(UUID id, CurrentUser user, NewFinding f) {
        return act(id, user, a -> a.addFinding(user.userId(), UUID.randomUUID(), f.category(), f.severity(), f.description(),
                f.evidence(), clock.instant()));
    }

    @Transactional
    @Audited(action = "audit.remove-finding", subjectType = "AUDIT", subjectId = "#id")
    public AuditView removeFinding(UUID id, UUID findingId, CurrentUser user) {
        return act(id, user, a -> a.removeFinding(user.userId(), findingId, clock.instant()));
    }

    @Transactional
    @Audited(action = "audit.close", subjectType = "AUDIT", subjectId = "#id")
    public AuditView close(UUID id, CurrentUser user, Outcome outcome, String summary) {
        return act(id, user, a -> {
            var now = clock.instant();
            a.close(user.userId(), outcome, summary, now);
            publisher.publishEvent(new AuditClosed(UUID.randomUUID(), now, a.id(), a.supplierId(), a.standard(),
                    outcome.name(), a.count(FindingSeverity.MINOR), a.count(FindingSeverity.MAJOR),
                    a.count(FindingSeverity.CRITICAL)));
        });
    }

    @Transactional
    @Audited(action = "audit.cancel", subjectType = "AUDIT", subjectId = "#id")
    public AuditView cancel(UUID id, CurrentUser user, String reason) {
        return act(id, user, a -> a.cancel(reason, clock.instant()));
    }

    private AuditView act(UUID id, CurrentUser user, Consumer<Audit> action) {
        var audit = visible(id, user);
        action.accept(audit);
        return view(audits.save(audit), true);
    }

    /** Hides audits the caller may not see behind a 404, so their existence does not leak. */
    private Audit visible(UUID id, CurrentUser user) {
        return audits.findById(id).filter(a -> canSee(a, user))
                .orElseThrow(() -> new NotFoundException("Audit " + id + " not found"));
    }

    private static boolean canSee(Audit a, CurrentUser user) {
        return user.has(Role.OFFICER)
                || isAssigned(a, user)
                || (user.has(Role.SUPPLIER) && a.supplierId().equals(user.supplierId()));
    }

    private static boolean isAssigned(Audit a, CurrentUser user) {
        return user.has(Role.AUDITOR) && a.auditorId().equals(user.userId());
    }

    private AuditView view(Audit audit, boolean withFindings) {
        var name = views.supplier(audit.supplierId()).map(s -> s.name()).orElse(null);
        List<Finding> findings = withFindings
                ? audit.findings().stream().sorted(Comparator.comparing(Finding::recordedAt)
                        .thenComparing(Finding::id)).toList()
                : null;
        return new AuditView(AuditQueries.of(audit, name), findings);
    }
}
