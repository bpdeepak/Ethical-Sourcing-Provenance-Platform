package com.ethicalsource.compliance.alerts;

import com.ethicalsource.compliance.alerts.events.AlertRaised;
import com.ethicalsource.compliance.rules.Violation;
import com.ethicalsource.compliance.rules.ViolationRecorded;
import java.time.Clock;
import java.time.ZoneOffset;
import java.util.UUID;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.context.event.EventListener;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Raises one alert per (rule, subject) while live and links every later violation to it. */
@Service
public class AlertRaiser {

    private static final int ATTEMPTS = 3;

    private final JdbcClient jdbc;
    private final AlertRepository alerts;
    private final ApplicationEventPublisher publisher;
    private final Clock clock;

    AlertRaiser(JdbcClient jdbc, AlertRepository alerts, ApplicationEventPublisher publisher, Clock clock) {
        this.jdbc = jdbc;
        this.alerts = alerts;
        this.publisher = publisher;
        this.clock = clock;
    }

    @EventListener
    void on(ViolationRecorded recorded) {
        raiseOrLink(recorded.violation());
    }

    /** Needs the violation row to exist already; publishes AlertRaised only when it inserted the alert. */
    @Transactional
    public Alert raiseOrLink(Violation v) {
        var now = clock.instant();
        // DO NOTHING instead of catching the unique violation, which would abort the whole transaction
        var alertId = UUID.randomUUID();
        for (int attempt = 0; attempt < ATTEMPTS; attempt++) {
            int inserted = jdbc.sql("""
                    INSERT INTO alert (id, rule_id, violation_id, supplier_id, severity, title, dedupe_key, status,
                                       raised_at, updated_at)
                    VALUES (:id, :rule, :violation, :supplier, :severity, :title, :key, 'OPEN', :at, :at)
                    ON CONFLICT (rule_id, dedupe_key) WHERE status IN ('OPEN', 'ACKNOWLEDGED') DO NOTHING""")
                    .param("id", alertId).param("rule", v.ruleId()).param("violation", v.id())
                    .param("supplier", v.supplierId()).param("severity", v.severity().name())
                    .param("title", v.title()).param("key", v.dedupeKey()).param("at", now.atOffset(ZoneOffset.UTC))
                    .update();
            if (inserted == 1) {
                link(v, alertId);
                publisher.publishEvent(new AlertRaised(UUID.randomUUID(), now, alertId, v.ruleId(),
                        v.ruleType().name(), v.supplierId(), v.severity().name(), v.title(), v.id()));
                return alerts.findById(alertId).orElseThrow();
            }
            // The live alert can be closed between the conflict and this read, hence the retry
            var live = jdbc.sql("""
                    SELECT id FROM alert WHERE rule_id = :rule AND dedupe_key = :key
                    AND status IN ('OPEN', 'ACKNOWLEDGED')""")
                    .param("rule", v.ruleId()).param("key", v.dedupeKey()).query(UUID.class).optional();
            if (live.isPresent()) {
                link(v, live.get());
                return alerts.findById(live.get()).orElseThrow();
            }
        }
        throw new IllegalStateException("Could not raise or find a live alert for rule " + v.ruleId()
                + " and key " + v.dedupeKey());
    }

    private void link(Violation v, UUID alertId) {
        jdbc.sql("UPDATE rule_violation SET alert_id = :alert WHERE id = :id")
                .param("alert", alertId).param("id", v.id()).update();
    }
}
