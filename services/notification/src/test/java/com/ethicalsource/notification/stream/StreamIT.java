package com.ethicalsource.notification.stream;

import static org.assertj.core.api.Assertions.assertThat;

import com.ethicalsource.notification.NotificationIT;
import com.ethicalsource.notification.TestTokens;
import com.zaxxer.hikari.HikariDataSource;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.Timer;
import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.boot.web.server.context.WebServerApplicationContext;
import tools.jackson.databind.JsonNode;

@ExtendWith(OutputCaptureExtension.class)
class StreamIT extends NotificationIT {

    private static final String COMMENT = ":";
    private static final String END = "end";
    private static final HttpClient HTTP = HttpClient.newHttpClient();

    @LocalServerPort private int port;
    @Autowired private MeterRegistry meters;
    @Autowired private HikariDataSource pool;
    @Autowired private StreamLifecycle lifecycle;

    private final List<Client> clients = new ArrayList<>();
    private final String user = UUID.randomUUID().toString();
    private final String otherUser = UUID.randomUUID().toString();

    @BeforeEach
    void listenerIsConnected() {
        await().until(() -> !listeners().isEmpty());
    }

    @AfterEach
    void closeClients() throws IOException {
        for (var client : clients) {
            client.body.close();
        }
        await().until(() -> openStreams() == 0);
    }

    @Test
    void syncComesFirst() throws Exception {
        publishAudit(user, "SUP-001");
        await().until(() -> stored() == 2);

        var client = open(auditor(user, 60));

        assertThat(client.response.statusCode()).isEqualTo(200);
        assertThat(client.header("Content-Type")).startsWith("text/event-stream");
        assertThat(client.header("Cache-Control")).isEqualTo("no-store");
        assertThat(client.header("X-Accel-Buffering")).isEqualTo("no");
        var first = client.events.poll(5, TimeUnit.SECONDS);
        assertThat(first).isEqualTo(new Event("sync", json.readTree("{\"unread\":1}")));
    }

    @Test
    void aNewEventArrivesAsTheViewersNotification() throws Exception {
        var client = open(auditor(user, 60));
        client.next("sync");

        var auditId = publishAudit(user, "SUP-001");

        var notification = client.next("notification").json();
        assertThat(notification.get("kind").asString()).isEqualTo("AUDIT_ASSIGNED");
        assertThat(notification.get("subjectId").asString()).isEqualTo(auditId);
        assertThat(notification.get("read").asBoolean()).isFalse();
    }

    @Test
    void onlyOwnAudience() throws Exception {
        var supplier = open(TestTokens.bearer(user, "SUP-003", inSeconds(60), "supplier"));
        var auditor = open(auditor(otherUser, 60));
        supplier.next("sync");
        auditor.next("sync");

        publishAudit(UUID.randomUUID().toString(), "SUP-002");
        // Same key, so the foreign event is handled before this one
        var own = publishAudit(otherUser, "SUP-003");

        assertThat(supplier.nextAuditId()).isEqualTo(own);
        assertThat(auditor.nextAuditId()).isEqualTo(own);
    }

    @Test
    void aUserInSeveralAudiencesGetsEachNotificationOnce() throws Exception {
        var client = open(TestTokens.bearer(user, null, inSeconds(60), "officer", "auditor"));
        client.next("sync");

        var first = publishAudit(user, "SUP-002");
        var second = publishAudit(user, "SUP-002");

        assertThat(client.nextAuditId()).isEqualTo(first);
        assertThat(client.nextAuditId()).isEqualTo(second);
    }

    @Test
    void reconnectSyncsMissedNotifications() throws Exception {
        var before = open(auditor(user, 60));
        assertThat(before.next("sync").json().get("unread").asInt()).isZero();
        before.body.close();

        publishAudit(user, "SUP-001");
        await().until(() -> stored() == 2);

        assertThat(open(auditor(user, 60)).next("sync").json().get("unread").asInt()).isEqualTo(1);
    }

    @Test
    void endsQuietlyWhenTheTokenExpires(CapturedOutput output) throws Exception {
        long finished = finishedStreamRequests();
        int logged = output.length();
        var client = open(auditor(user, 2));
        client.next("sync");

        client.next(END);

        await().until(() -> openStreams() == 0 && finishedStreamRequests() > finished);
        assertThat(output.subSequence(logged, output.length())).doesNotContain("Exception", "Access Denied");
    }

    @Test
    void aLostClientFreesItsSlotQuietly(CapturedOutput output) throws Exception {
        long finished = finishedStreamRequests();
        int logged = output.length();
        var client = open(auditor(user, 60));
        client.next("sync");
        assertThat(openStreams()).isEqualTo(1);

        client.body.close();

        await().until(() -> openStreams() == 0 && finishedStreamRequests() > finished);
        assertThat(output.subSequence(logged, output.length())).doesNotContain("Exception", "Access Denied");
    }

    @Test
    void theSixthStreamOfOneUserIsRefused() throws Exception {
        for (int i = 0; i < 5; i++) {
            open(auditor(user, 60)).next("sync");
        }

        var refused = HTTP.send(request(auditor(user, 60)), HttpResponse.BodyHandlers.ofString());

        assertThat(refused.statusCode()).isEqualTo(429);
        assertThat(refused.headers().firstValue("Retry-After")).contains("30");
        assertThat(refused.headers().firstValue("Content-Type")).contains("application/problem+json");
        assertThat(json.readTree(refused.body()).get("type").asString())
                .isEqualTo("https://errors.ethicalsource.dev/too-many-streams");
        open(auditor(otherUser, 60)).next("sync");
    }

    @Test
    void idleStreamsBeatAndHoldNoPooledConnection() throws Exception {
        var client = open(auditor(user, 60));
        client.next("sync");

        client.next(COMMENT);
        client.next(COMMENT);

        await().until(() -> pool.getHikariPoolMXBean().getActiveConnections() == 0);
        assertThat(openStreams()).isEqualTo(1);
    }

    @Test
    void aBrokenListenConnectionIsReplacedAndStreamsSync() throws Exception {
        var client = open(auditor(user, 60));
        client.next("sync");
        var before = listeners();

        for (int pid : before) {
            jdbc.sql("SELECT pg_terminate_backend(:pid)").param("pid", pid).query().singleRow();
        }

        client.next("sync");
        assertThat(listeners()).isNotEmpty().doesNotContainAnyElementsOf(before);
        var auditId = publishAudit(user, "SUP-001");
        assertThat(client.nextAuditId()).isEqualTo(auditId);
    }

    @Test
    void stoppingEndsStreamsBeforeTheWebServerWaitsForRequests() throws Exception {
        assertThat(lifecycle.getPhase()).isGreaterThan(WebServerApplicationContext.GRACEFUL_SHUTDOWN_PHASE);
        var client = open(auditor(user, 60));
        client.next("sync");

        lifecycle.stop();
        try {
            client.next(END);
            await().until(() -> listeners().isEmpty());
        } finally {
            lifecycle.start();
        }

        await().until(() -> !listeners().isEmpty());
        open(auditor(user, 60)).next("sync");
    }

    @Test
    void rolesWithoutAnInboxAreForbidden() throws Exception {
        var refused = HTTP.send(request(TestTokens.bearer(user, null, inSeconds(60), "service")),
                HttpResponse.BodyHandlers.ofString());

        assertThat(refused.statusCode()).isEqualTo(403);
        assertThat(json.readTree(refused.body()).get("type").asString())
                .isEqualTo("https://errors.ethicalsource.dev/forbidden");
    }

    private static String auditor(String sub, int seconds) {
        return TestTokens.bearer(sub, null, inSeconds(seconds), "auditor");
    }

    private static Instant inSeconds(int seconds) {
        return Instant.now().plusSeconds(seconds);
    }

    /** Tells the auditor and the supplier; returns the audit's id. */
    private static String publishAudit(String auditorId, String supplierId) {
        var auditId = UUID.randomUUID().toString();
        publish("compliance.events.v1", "stream-it", """
                {"eventId":"%s","type":"compliance.AuditScheduled","version":1,"occurredAt":"%s","producer":"test",
                 "subject":"%s","payload":{"auditId":"%s","supplierId":"%s","siteId":null,"standard":"SA8000",
                 "auditorId":"%s","dueDate":"2027-01-15"}}""".formatted(UUID.randomUUID(), Instant.now(), supplierId,
                auditId, supplierId, auditorId));
        return auditId;
    }

    private long stored() {
        return jdbc.sql("SELECT count(*) FROM notification").query(Long.class).single();
    }

    private double openStreams() {
        return meters.get("esp.notifications.streams").gauge().value();
    }

    private long finishedStreamRequests() {
        return meters.find("http.server.requests").tag("uri", "/api/notifications/stream").timers().stream()
                .mapToLong(Timer::count).sum();
    }

    /** Backends that have reached LISTEN, not only connected. */
    private List<Integer> listeners() {
        return jdbc.sql("""
                SELECT pid FROM pg_stat_activity
                WHERE application_name = 'notification-listen' AND query IN ('LISTEN esp_notification', 'SELECT 1')
                """).query(Integer.class).list();
    }

    private HttpRequest request(String bearer) {
        return HttpRequest.newBuilder(URI.create("http://localhost:" + port + "/api/notifications/stream"))
                .header("Authorization", bearer).header("Accept", "text/event-stream").build();
    }

    private Client open(String bearer) throws IOException, InterruptedException {
        var client = new Client(HTTP.send(request(bearer), HttpResponse.BodyHandlers.ofInputStream()));
        clients.add(client);
        Thread.startVirtualThread(client::read);
        return client;
    }

    private record Event(String name, JsonNode json) {}

    private final class Client {

        private final HttpResponse<InputStream> response;
        private final InputStream body;
        private final BlockingQueue<Event> events = new LinkedBlockingQueue<>();

        Client(HttpResponse<InputStream> response) {
            this.response = response;
            this.body = response.body();
        }

        String header(String name) {
            return response.headers().firstValue(name).orElse(null);
        }

        String nextAuditId() throws InterruptedException {
            return next("notification").json().get("subjectId").asString();
        }

        /** The next event of this name, skipping others, within the 5 s the stream promises. */
        Event next(String name) throws InterruptedException {
            long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(5);
            while (true) {
                var event = events.poll(deadline - System.nanoTime(), TimeUnit.NANOSECONDS);
                assertThat(event).as("a '%s' event within 5 s", name).isNotNull();
                if (event.name.equals(name)) {
                    return event;
                }
            }
        }

        void read() {
            var name = "";
            try (var lines = new BufferedReader(new InputStreamReader(body, StandardCharsets.UTF_8))) {
                for (var line = lines.readLine(); line != null; line = lines.readLine()) {
                    if (line.startsWith(COMMENT)) {
                        events.add(new Event(COMMENT, null));
                    } else if (line.startsWith("event:")) {
                        name = line.substring("event:".length());
                    } else if (line.startsWith("data:")) {
                        events.add(new Event(name, json.readTree(line.substring("data:".length()))));
                    }
                }
                events.add(new Event(END, null));
            } catch (IOException e) {
                // A cut connection is not a clean end
                events.add(new Event("broken", null));
            }
        }
    }
}
