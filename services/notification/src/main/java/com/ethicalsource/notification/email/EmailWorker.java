package com.ethicalsource.notification.email;

import com.ethicalsource.notification.directory.Recipient;
import com.ethicalsource.notification.directory.RecipientDirectory;
import com.ethicalsource.notification.inbox.NotificationKind;
import com.ethicalsource.notification.inbox.Preference;
import com.ethicalsource.notification.inbox.PreferenceService;
import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import java.time.Duration;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.mail.MailException;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.security.oauth2.core.OAuth2AuthorizationException;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClientResponseException;

/**
 * Sends the queued emails. Jobs are claimed one at a time and the lease is renewed before each send, so a long run
 * never leaves an unstarted job or a half-sent one for a second worker to repeat.
 */
@Component
public class EmailWorker {

    private static final Logger log = LoggerFactory.getLogger(EmailWorker.class);
    private static final int MAX_ATTEMPTS = 8;
    private static final int MAX_JOBS_PER_RUN = 100;

    private final EmailJobs jobs;
    private final RecipientDirectory directory;
    private final PreferenceService preferences;
    private final EmailComposer composer;
    private final JavaMailSender mail;
    private final Duration backoff;
    private final Duration maxBackoff;
    private final Counter failed;

    EmailWorker(EmailJobs jobs, RecipientDirectory directory, PreferenceService preferences, EmailComposer composer,
            JavaMailSender mail, @Value("${esp.email.retry-backoff}") Duration backoff,
            @Value("${esp.email.retry-max-backoff}") Duration maxBackoff, MeterRegistry meters) {
        this.jobs = jobs;
        this.directory = directory;
        this.preferences = preferences;
        this.composer = composer;
        this.mail = mail;
        this.backoff = backoff;
        this.maxBackoff = maxBackoff;
        this.failed = meters.counter("esp.notifications.email_failed");
    }

    @Scheduled(fixedDelayString = "${esp.email.poll-interval}", initialDelayString = "${esp.email.poll-interval}")
    public void run() {
        for (int i = 0; i < MAX_JOBS_PER_RUN; i++) {
            var job = jobs.claim();
            if (job.isEmpty()) {
                return;
            }
            process(job.get());
        }
    }

    private void process(EmailJobs.Job job) {
        var id = job.notificationId();
        try {
            var content = jobs.content(id);
            RuntimeException failure = null;
            for (Recipient recipient : directory.find(content.audience())) {
                if (jobs.sent(id, recipient.userId())
                        || !wants(preferences.forUser(recipient.userId()), content)) {
                    continue;
                }
                var renewed = jobs.renew(job);
                if (renewed.isEmpty()) {
                    return;
                }
                job = renewed.get();
                try {
                    mail.send(composer.compose(content.title(), content.body(), recipient.email()));
                } catch (MailException e) {
                    // The others still get theirs; the retry skips whoever is recorded
                    failure = e;
                    continue;
                }
                jobs.recordSent(id, recipient.userId());
            }
            if (failure != null) {
                throw failure;
            }
            jobs.done(job);
        } catch (RuntimeException e) {
            fail(job, e);
        }
    }

    private static boolean wants(Preference preference, EmailJobs.Content content) {
        return preference.emailEnabled() && (content.kind() != NotificationKind.ALERT_RAISED
                || content.severity().compareTo(preference.minSeverity()) >= 0);
    }

    private void fail(EmailJobs.Job job, RuntimeException e) {
        int attempt = job.attempts() + 1;
        // Never the message or stack trace: mail and HTTP errors quote addresses and bodies
        log.warn("Email attempt {} for notification {} failed: {}", attempt, job.notificationId(), describe(e));
        if (attempt >= MAX_ATTEMPTS) {
            if (jobs.giveUp(job)) {
                failed.increment();
            }
            return;
        }
        var delay = backoff.multipliedBy(1L << (attempt - 1));
        jobs.retry(job, delay.compareTo(maxBackoff) < 0 ? delay : maxBackoff);
    }

    private static String describe(RuntimeException e) {
        return switch (e) {
            case RestClientResponseException response -> "HTTP " + response.getStatusCode().value();
            case OAuth2AuthorizationException auth -> "OAuth2 " + auth.getError().getErrorCode();
            default -> e.getClass().getSimpleName();
        };
    }
}
