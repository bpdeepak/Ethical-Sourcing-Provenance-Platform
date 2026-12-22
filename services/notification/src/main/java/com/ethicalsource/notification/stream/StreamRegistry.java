package com.ethicalsource.notification.stream;

import com.ethicalsource.notification.inbox.InboxQueries;
import com.ethicalsource.platform.security.CurrentUser;
import io.micrometer.core.instrument.Gauge;
import io.micrometer.core.instrument.MeterRegistry;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

/** The streams open on this replica. */
@Component
public class StreamRegistry {

    // Only a stream's own writer removes it, as its last step, so a slot is freed exactly once
    private final Set<ClientStream> streams = ConcurrentHashMap.newKeySet();
    private final InboxQueries queries;
    private final Clock clock;
    private final Duration heartbeat;
    private final int maxPerUser;
    private final int queueSize;
    private boolean closing;

    StreamRegistry(InboxQueries queries, Clock clock, MeterRegistry meters,
            @Value("${esp.stream.heartbeat}") Duration heartbeat,
            @Value("${esp.stream.max-per-user}") int maxPerUser,
            @Value("${esp.stream.queue-size}") int queueSize) {
        this.queries = queries;
        this.clock = clock;
        this.heartbeat = heartbeat;
        this.maxPerUser = maxPerUser;
        this.queueSize = queueSize;
        Gauge.builder("esp.notifications.streams", streams, Set::size)
                .description("Open notification streams on this replica")
                .register(meters);
    }

    /** Ends by itself at {@code expiresAt}. */
    public SseEmitter open(CurrentUser user, Instant expiresAt) {
        // No container timeout: the stream ends itself, and a timeout dispatch would log an error
        return open(user, expiresAt, new SseEmitter(0L));
    }

    SseEmitter open(CurrentUser user, Instant expiresAt, SseEmitter emitter) {
        var stream = new ClientStream(user, emitter, queries, heartbeat,
                Duration.between(clock.instant(), expiresAt), queueSize);
        register(stream);
        Thread.ofVirtual().name("notification-stream").start(() -> {
            try {
                stream.write();
            } finally {
                streams.remove(stream);
            }
        });
        return emitter;
    }

    // One lock for counting and adding, so parallel requests cannot pass the limit together
    private synchronized void register(ClientStream stream) {
        if (streams.stream().filter(s -> s.userId().equals(stream.userId())).count() >= maxPerUser) {
            throw new TooManyStreamsException(maxPerUser);
        }
        streams.add(stream);
        if (closing) {
            stream.close();
        }
    }

    void notificationStored(UUID id) {
        streams.forEach(s -> s.notificationStored(id));
    }

    void syncAll() {
        streams.forEach(ClientStream::sync);
    }

    /** Ends every stream, and any that opens before {@link #reopen()}. */
    synchronized void closeAll() {
        closing = true;
        streams.forEach(ClientStream::close);
    }

    synchronized void reopen() {
        closing = false;
    }
}
