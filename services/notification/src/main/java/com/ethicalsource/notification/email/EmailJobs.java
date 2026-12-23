package com.ethicalsource.notification.email;

import com.ethicalsource.notification.inbox.Audience;
import com.ethicalsource.notification.inbox.NotificationKind;
import com.ethicalsource.notification.inbox.Severity;
import java.time.Clock;
import java.time.Duration;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.Optional;
import java.util.UUID;
import org.jspecify.annotations.Nullable;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

/**
 * The email queue. Every statement commits on its own, so nothing is held open while a job runs. A claimed job is
 * leased by pushing next_attempt_at ahead; later writes apply only while that lease is still this worker's.
 */
@Component
class EmailJobs {

    record Job(UUID notificationId, int attempts, OffsetDateTime lease) {}

    record Content(Audience audience, NotificationKind kind, @Nullable Severity severity, String title, String body) {}

    private final JdbcClient jdbc;
    private final Clock clock;
    private final Duration leaseTime;

    EmailJobs(JdbcClient jdbc, Clock clock, @Value("${esp.email.lease}") Duration leaseTime) {
        this.jdbc = jdbc;
        this.clock = clock;
        this.leaseTime = leaseTime;
    }

    /** Leases the longest-due job, skipping any another worker is claiming. */
    Optional<Job> claim() {
        var lease = after(leaseTime);
        return jdbc.sql("""
                UPDATE email_job SET next_attempt_at = :lease
                WHERE notification_id = (SELECT notification_id FROM email_job
                        WHERE status = 'PENDING' AND next_attempt_at <= :now
                        ORDER BY next_attempt_at LIMIT 1 FOR UPDATE SKIP LOCKED)
                RETURNING notification_id, attempts""")
                .param("lease", lease)
                .param("now", after(Duration.ZERO))
                .query((rs, row) -> new Job(rs.getObject("notification_id", UUID.class), rs.getInt("attempts"), lease))
                .optional();
    }

    /** Extends the lease, or returns empty when another worker has since taken the job. */
    Optional<Job> renew(Job job) {
        var lease = after(leaseTime);
        return update(job, "PENDING", job.attempts(), lease)
                ? Optional.of(new Job(job.notificationId(), job.attempts(), lease))
                : Optional.empty();
    }

    void done(Job job) {
        update(job, "DONE", job.attempts(), job.lease());
    }

    void retry(Job job, Duration delay) {
        update(job, "PENDING", job.attempts() + 1, after(delay));
    }

    /** False when the lease was lost, so the job is not this worker's to count. */
    boolean giveUp(Job job) {
        return update(job, "FAILED", job.attempts() + 1, job.lease());
    }

    Content content(UUID notificationId) {
        return jdbc.sql("""
                SELECT audience_type, audience_key, kind, severity, title, body FROM notification WHERE id = :id""")
                .param("id", notificationId)
                .query((rs, row) -> {
                    var severity = rs.getString("severity");
                    return new Content(
                            new Audience(Audience.Type.valueOf(rs.getString("audience_type")),
                                    rs.getString("audience_key")),
                            NotificationKind.valueOf(rs.getString("kind")),
                            severity == null ? null : Severity.valueOf(severity),
                            rs.getString("title"), rs.getString("body"));
                })
                .single();
    }

    boolean sent(UUID notificationId, String userId) {
        return jdbc.sql("SELECT EXISTS (SELECT 1 FROM email_sent WHERE notification_id = :id AND user_id = :user)")
                .param("id", notificationId)
                .param("user", userId)
                .query(Boolean.class)
                .single();
    }

    void recordSent(UUID notificationId, String userId) {
        jdbc.sql("""
                INSERT INTO email_sent (notification_id, user_id, sent_at) VALUES (:id, :user, :now)
                ON CONFLICT DO NOTHING""")
                .param("id", notificationId)
                .param("user", userId)
                .param("now", after(Duration.ZERO))
                .update();
    }

    private boolean update(Job job, String status, int attempts, OffsetDateTime nextAttemptAt) {
        return jdbc.sql("""
                UPDATE email_job SET status = :status, attempts = :attempts, next_attempt_at = :next
                WHERE notification_id = :id AND next_attempt_at = :lease""")
                .param("status", status)
                .param("attempts", attempts)
                .param("next", nextAttemptAt)
                .param("id", job.notificationId())
                .param("lease", job.lease())
                .update() == 1;
    }

    private OffsetDateTime after(Duration delay) {
        // milliseconds survive the round trip to Postgres, so a lease still equals itself
        return clock.instant().plus(delay).truncatedTo(ChronoUnit.MILLIS).atOffset(ZoneOffset.UTC);
    }
}
