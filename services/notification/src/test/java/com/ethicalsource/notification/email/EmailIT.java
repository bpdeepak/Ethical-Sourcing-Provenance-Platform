package com.ethicalsource.notification.email;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.reset;

import com.ethicalsource.notification.NotificationIT;
import com.ethicalsource.notification.directory.Recipient;
import com.ethicalsource.notification.inbox.Audience;
import io.micrometer.core.instrument.MeterRegistry;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentMatcher;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.mail.MailSendException;
import org.springframework.mail.SimpleMailMessage;
import org.springframework.web.client.ResourceAccessException;

class EmailIT extends NotificationIT {

    private static final String OFFICER = "officer@demo.esp";
    private static final String AUDITOR_ID = "a2000000-0000-4000-8000-000000000001";

    @Autowired private EmailWorker worker;
    @Autowired private MeterRegistry meters;

    @Test
    void aHighAlertReachesTheOfficerAndAMediumOneDoesNot() {
        var high = publishAlert("HIGH", "high one", Instant.now());
        var medium = publishAlert("MEDIUM", "medium one", Instant.now());
        await().until(() -> jobs(high) + jobs(medium) == 2);

        worker.run();

        assertThat(mailbox()).containsExactly(new Mail(OFFICER, "high one"));
        assertThat(statuses()).containsExactly("DONE", "DONE");
    }

    @Test
    void emailTurnedOffSendsNothingAndEndsTheJob() {
        var officerId = recipients.find(Audience.officers()).getFirst().userId();
        jdbc.sql("INSERT INTO preference VALUES (:user, false, 'LOW', now())").param("user", officerId).update();
        job("OFFICER", "", "ALERT_RAISED", "CRITICAL");

        worker.run();

        assertThat(mailbox()).isEmpty();
        assertThat(statuses()).containsExactly("DONE");
    }

    @Test
    void anAuditorGetsAnAssignmentWhateverTheMinimumSeverity() {
        jdbc.sql("INSERT INTO preference VALUES (:user, true, 'CRITICAL', now())").param("user", AUDITOR_ID).update();
        job("USER", AUDITOR_ID, "AUDIT_ASSIGNED", null);

        worker.run();

        assertThat(mailbox()).containsExactly(new Mail("auditor@demo.esp", "title"));
    }

    @Test
    void noMatchingRecipientEndsTheJob() {
        job("SUPPLIER", "SUP-999", "AUDIT_CLOSED", null);

        worker.run();

        assertThat(mailbox()).isEmpty();
        assertThat(statuses()).containsExactly("DONE");
    }

    @Test
    void oldEventsAreNotEmailed() {
        var old = publishAlert("CRITICAL", "old", Instant.now().minus(Duration.ofHours(2)));
        await().until(() -> jdbc.sql("SELECT count(*) FROM notification WHERE source_event_id = :id")
                .param("id", old).query(Long.class).single() == 1);

        worker.run();

        assertThat(jobs(old)).isZero();
        assertThat(mailbox()).isEmpty();
    }

    @Test
    void anSmtpOutageIsRetriedAndDeliveredOnce() {
        job("OFFICER", "", "ALERT_RAISED", "HIGH");
        int port = mailSender.getPort();
        try {
            mailSender.setPort(1);
            worker.run();
        } finally {
            mailSender.setPort(port);
        }
        assertThat(statuses()).containsExactly("PENDING");
        assertThat(attempts()).isEqualTo(1);
        assertThat(secondsUntilNextAttempt()).isBetween(20L, 30L);

        makeDue();
        worker.run();
        makeDue();
        worker.run();

        assertThat(mailbox()).containsExactly(new Mail(OFFICER, "title"));
        assertThat(statuses()).containsExactly("DONE");
    }

    @Test
    void aRetrySendsOnlyToTheRecipientThatFailed() {
        doReturn(List.of(new Recipient("u1", "one@demo.esp"), new Recipient("u2", "two@demo.esp")))
                .when(recipients).find(any());
        doThrow(new MailSendException("refused")).when(mailSender).send(argThat(to("two@demo.esp")));
        job("OFFICER", "", "ALERT_RAISED", "HIGH");

        worker.run();
        assertThat(mailbox()).containsExactly(new Mail("one@demo.esp", "title"));
        assertThat(statuses()).containsExactly("PENDING");

        reset(mailSender);
        makeDue();
        worker.run();

        assertThat(mailbox()).containsExactlyInAnyOrder(
                new Mail("one@demo.esp", "title"), new Mail("two@demo.esp", "title"));
        assertThat(statuses()).containsExactly("DONE");
    }

    @Test
    void aKeycloakFailureIsAFailedAttemptAndTheNextJobStillRuns() {
        doThrow(new ResourceAccessException("down")).when(recipients).find(Audience.officers());
        var broken = job("OFFICER", "", "ALERT_RAISED", "HIGH");
        job("USER", AUDITOR_ID, "AUDIT_ASSIGNED", null);

        worker.run();

        assertThat(mailbox()).extracting(Mail::to).containsExactly("auditor@demo.esp");
        assertThat(jdbc.sql("SELECT status || attempts FROM email_job WHERE notification_id = :id")
                .param("id", broken).query(String.class).single()).isEqualTo("PENDING1");
    }

    @Test
    void theEighthFailureGivesUpAndIsCounted() {
        doThrow(new ResourceAccessException("down")).when(recipients).find(any());
        job("OFFICER", "", "ALERT_RAISED", "HIGH");
        var counter = meters.get("esp.notifications.email_failed").counter();
        double before = counter.count();

        for (int i = 0; i < 7; i++) {
            makeDue();
            worker.run();
        }
        assertThat(statuses()).containsExactly("PENDING");
        assertThat(secondsUntilNextAttempt()).isBetween(1790L, 1800L);
        makeDue();
        worker.run();

        assertThat(statuses()).containsExactly("FAILED");
        assertThat(attempts()).isEqualTo(8);
        assertThat(counter.count() - before).isEqualTo(1);
    }

    @Test
    void twoWorkersAtOnceSendOneEmail() {
        doAnswer(call -> {
            Thread.sleep(500);
            return call.callRealMethod();
        }).when(mailSender).send(any(SimpleMailMessage.class));
        job("OFFICER", "", "ALERT_RAISED", "HIGH");

        CompletableFuture.allOf(CompletableFuture.runAsync(worker::run), CompletableFuture.runAsync(worker::run))
                .join();

        assertThat(mailbox()).containsExactly(new Mail(OFFICER, "title"));
    }

    @Test
    void aWorkerThatLostItsLeaseSendsNothingAndLeavesTheRow() {
        doAnswer(call -> {
            takeOver();
            return List.of(new Recipient("u1", "one@demo.esp"));
        }).when(recipients).find(any());
        job("OFFICER", "", "ALERT_RAISED", "HIGH");

        worker.run();

        assertThat(mailbox()).isEmpty();
        assertThat(row()).isEqualTo("PENDING 0 2099");
    }

    @Test
    void aWorkerThatLostItsLeaseDoesNotCountAGiveUp() {
        doAnswer(call -> {
            takeOver();
            throw new ResourceAccessException("down");
        }).when(recipients).find(any());
        job("OFFICER", "", "ALERT_RAISED", "HIGH");
        jdbc.sql("UPDATE email_job SET attempts = 7").update();
        var counter = meters.get("esp.notifications.email_failed").counter();
        double before = counter.count();

        worker.run();

        assertThat(row()).isEqualTo("PENDING 7 2099");
        assertThat(counter.count()).isEqualTo(before);
    }

    // What a second worker's claim does to the row
    private void takeOver() {
        jdbc.sql("UPDATE email_job SET next_attempt_at = '2099-01-01T00:00:00Z'").update();
    }

    private String row() {
        return jdbc.sql("SELECT concat_ws(' ', status, attempts, extract(year FROM next_attempt_at)) FROM email_job")
                .query(String.class).single();
    }

    private static ArgumentMatcher<SimpleMailMessage> to(String address) {
        return mail -> mail != null && address.equals(mail.getTo()[0]);
    }

    private UUID job(String audienceType, String audienceKey, String kind, String severity) {
        var id = UUID.randomUUID();
        jdbc.sql("""
                INSERT INTO notification VALUES (:id, :id, :type, :key, :kind, :severity, 'title', 'body',
                        'ALERT', 'A-1', NULL, now(), now())""")
                .param("id", id).param("type", audienceType).param("key", audienceKey).param("kind", kind)
                .param("severity", severity).update();
        jdbc.sql("INSERT INTO email_job (notification_id, next_attempt_at) VALUES (:id, now() - interval '1 second')")
                .param("id", id).update();
        return id;
    }

    private UUID publishAlert(String severity, String title, Instant at) {
        var id = UUID.randomUUID();
        publish("compliance.events.v1", "SUP-001", """
                {"eventId":"%s","type":"compliance.AlertRaised","version":1,"occurredAt":"%s","producer":"test",
                 "subject":"SUP-001","payload":{"alertId":"%s","ruleId":"%s","ruleType":"YIELD_EXCEEDED","supplierId":"SUP-001",
                 "severity":"%s","title":"%s","violationId":"%s"}}"""
                .formatted(id, at, UUID.randomUUID(), UUID.randomUUID(), severity, title, UUID.randomUUID()));
        return id;
    }

    private long jobs(UUID sourceEventId) {
        return jdbc.sql("SELECT count(*) FROM email_job j JOIN notification n ON n.id = j.notification_id "
                + "WHERE n.source_event_id = :id").param("id", sourceEventId).query(Long.class).single();
    }

    private List<String> statuses() {
        return jdbc.sql("SELECT status FROM email_job").query(String.class).list();
    }

    private int attempts() {
        return jdbc.sql("SELECT attempts FROM email_job").query(Integer.class).single();
    }

    private long secondsUntilNextAttempt() {
        return jdbc.sql("SELECT round(extract(epoch FROM next_attempt_at - now())) FROM email_job")
                .query(Long.class).single();
    }

    private void makeDue() {
        jdbc.sql("UPDATE email_job SET next_attempt_at = now() - interval '1 second'").update();
    }
}
