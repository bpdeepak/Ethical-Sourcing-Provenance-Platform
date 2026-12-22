package com.ethicalsource.notification.stream;

import java.sql.DriverManager;
import java.sql.SQLException;
import java.time.Duration;
import java.util.Properties;
import java.util.UUID;
import org.postgresql.PGConnection;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.jdbc.autoconfigure.JdbcConnectionDetails;
import org.springframework.stereotype.Component;

/** Passes Postgres notifications to this replica's streams, over one connection outside the pool. */
@Component
class NotificationSignal {

    private static final Logger log = LoggerFactory.getLogger(NotificationSignal.class);
    private static final Duration FIRST_BACKOFF = Duration.ofMillis(500);

    private final JdbcConnectionDetails database;
    private final StreamRegistry registry;
    private final Duration checkInterval;
    private final Duration maxBackoff;
    private volatile Thread listener;

    NotificationSignal(JdbcConnectionDetails database, StreamRegistry registry,
            @Value("${esp.stream.listen-check-interval}") Duration checkInterval,
            @Value("${esp.stream.listen-max-backoff}") Duration maxBackoff) {
        this.database = database;
        this.registry = registry;
        this.checkInterval = checkInterval;
        this.maxBackoff = maxBackoff;
    }

    void start() {
        listener = Thread.ofVirtual().name("notification-listen").unstarted(this::run);
        listener.start();
    }

    void stop() {
        var stopping = listener;
        listener = null;
        if (stopping != null) {
            // Interrupting a virtual thread closes the socket it is reading, which ends the wait
            stopping.interrupt();
        }
    }

    private boolean running() {
        return listener == Thread.currentThread();
    }

    private void run() {
        var backoff = FIRST_BACKOFF;
        while (running()) {
            try (var connection = DriverManager.getConnection(database.getJdbcUrl(), properties());
                    var sql = connection.createStatement()) {
                sql.execute("LISTEN esp_notification");
                backoff = FIRST_BACKOFF;
                // Whatever was stored while nobody listened
                registry.syncAll();
                var postgres = connection.unwrap(PGConnection.class);
                while (running()) {
                    var notifications = postgres.getNotifications((int) checkInterval.toMillis());
                    for (var notification : notifications) {
                        registry.notificationStored(UUID.fromString(notification.getParameter()));
                    }
                    if (notifications.length == 0) {
                        // Silence looks the same on a dead connection
                        sql.execute("SELECT 1");
                    }
                }
            } catch (SQLException | RuntimeException e) {
                if (running()) {
                    log.warn("Lost the notification listener, reconnecting in {}", backoff, e);
                    sleep(backoff);
                    backoff = min(backoff.multipliedBy(2), maxBackoff);
                }
            }
        }
    }

    private Properties properties() {
        var properties = new Properties();
        properties.setProperty("user", database.getUsername());
        properties.setProperty("password", database.getPassword());
        properties.setProperty("ApplicationName", "notification-listen");
        // Bounds the check on a dead connection; waiting for notifications has its own timeout
        properties.setProperty("socketTimeout", "10");
        return properties;
    }

    private static Duration min(Duration a, Duration b) {
        return a.compareTo(b) < 0 ? a : b;
    }

    private static void sleep(Duration duration) {
        try {
            Thread.sleep(duration);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt(); // stop() already cleared the listener, so the loop ends
        }
    }
}
