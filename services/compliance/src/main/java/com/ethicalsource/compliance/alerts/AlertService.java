package com.ethicalsource.compliance.alerts;

import com.ethicalsource.compliance.alerts.AlertQueries.AlertRow;
import com.ethicalsource.compliance.alerts.AlertQueries.ViolationRow;
import com.ethicalsource.compliance.rules.Severity;
import com.ethicalsource.platform.auditing.Audited;
import com.ethicalsource.platform.web.NotFoundException;
import java.time.Clock;
import java.util.List;
import java.util.UUID;
import java.util.function.Consumer;
import org.jspecify.annotations.Nullable;
import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.data.domain.Page;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class AlertService {

    /** An alert row with the violations linked to it (empty in lists). */
    public record AlertView(AlertRow alert, List<ViolationRow> violations) {}

    private final AlertRepository alerts;
    private final AlertQueries queries;
    private final Clock clock;

    AlertService(AlertRepository alerts, AlertQueries queries, Clock clock) {
        this.alerts = alerts;
        this.queries = queries;
        this.clock = clock;
    }

    @Transactional(readOnly = true)
    public Page<AlertRow> list(@Nullable AlertStatus status, @Nullable Severity severity, @Nullable String supplierId,
            int page, int size) {
        return queries.list(status, severity, supplierId, page, size);
    }

    @Transactional(readOnly = true)
    public AlertView get(UUID id) {
        return view(id);
    }

    @Transactional
    @Audited(action = "alert.acknowledge", subjectType = "ALERT", subjectId = "#id")
    public AlertView acknowledge(UUID id, String userId, long version) {
        return act(id, version, a -> a.acknowledge(userId, null, clock.instant()));
    }

    @Transactional
    @Audited(action = "alert.resolve", subjectType = "ALERT", subjectId = "#id")
    public AlertView resolve(UUID id, String userId, String note, long version) {
        return act(id, version, a -> a.resolve(userId, note, clock.instant()));
    }

    @Transactional
    @Audited(action = "alert.dismiss", subjectType = "ALERT", subjectId = "#id")
    public AlertView dismiss(UUID id, String userId, String note, long version) {
        return act(id, version, a -> a.dismiss(userId, note, clock.instant()));
    }

    private AlertView act(UUID id, long version, Consumer<Alert> action) {
        var alert = alerts.findById(id).orElseThrow(() -> notFound(id));
        // Spring Data only checks the version it loaded, so the client's must be compared here
        if (alert.version() != version) {
            throw new OptimisticLockingFailureException("Alert " + id + " is at version " + alert.version()
                    + ", not " + version);
        }
        action.accept(alert);
        alerts.save(alert);
        return view(id);
    }

    private AlertView view(UUID id) {
        var row = queries.find(id).orElseThrow(() -> notFound(id));
        return new AlertView(row, queries.violations(id));
    }

    private static NotFoundException notFound(UUID id) {
        return new NotFoundException("Alert " + id + " not found");
    }
}
