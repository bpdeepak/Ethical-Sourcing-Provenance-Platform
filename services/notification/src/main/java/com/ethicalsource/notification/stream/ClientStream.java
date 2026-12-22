package com.ethicalsource.notification.stream;

import com.ethicalsource.notification.inbox.InboxQueries;
import com.ethicalsource.platform.security.CurrentUser;
import java.io.IOException;
import java.time.Duration;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.TimeUnit;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.MediaType;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

/** One open stream. Its writer thread alone touches the emitter; every other thread only queues or closes. */
final class ClientStream {

    private static final Logger log = LoggerFactory.getLogger(ClientStream.class);

    private sealed interface Signal {}

    private record Stored(UUID id) implements Signal {}

    private enum Control implements Signal { SYNC, WAKE }

    private final CurrentUser user;
    private final SseEmitter emitter;
    private final InboxQueries queries;
    private final long heartbeatNanos;
    private final long expiresAtNanos;
    private final BlockingQueue<Signal> queue;
    private volatile boolean closed;

    ClientStream(CurrentUser user, SseEmitter emitter, InboxQueries queries, Duration heartbeat, Duration lifetime,
            int queueSize) {
        this.user = user;
        this.emitter = emitter;
        this.queries = queries;
        this.heartbeatNanos = heartbeat.toNanos();
        this.expiresAtNanos = System.nanoTime() + lifetime.toNanos();
        this.queue = new ArrayBlockingQueue<>(queueSize);
        sync();
        emitter.onCompletion(this::close);
    }

    String userId() {
        return user.userId();
    }

    void sync() {
        offer(Control.SYNC);
    }

    void notificationStored(UUID id) {
        offer(new Stored(id));
    }

    /** Never blocks: container callbacks call this while holding locks the writer may want. */
    void close() {
        closed = true;
        // A full queue needs no wake-up, its writer is not waiting
        queue.offer(Control.WAKE);
    }

    private void offer(Signal signal) {
        if (!queue.offer(signal)) {
            close();
        }
    }

    /** The writer; returns once the stream has ended. */
    void write() {
        try {
            writeUntilClosed();
            emitter.complete();
        } catch (IOException e) {
            // The client is gone; the container ends the request, so completing here would race with it
            log.debug("Stream client disconnected", e);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            emitter.complete();
        } catch (RuntimeException e) {
            // The container may have ended the request between two writes
            if (!closed) {
                log.warn("Stream ended early, the client will reconnect", e);
            }
            emitter.complete();
        }
    }

    private void writeUntilClosed() throws IOException, InterruptedException {
        long lastWrite = System.nanoTime();
        while (!closed) {
            long now = System.nanoTime();
            long untilExpiry = expiresAtNanos - now;
            if (untilExpiry <= 0) {
                return;
            }
            long untilHeartbeat = lastWrite + heartbeatNanos - now;
            if (untilHeartbeat <= 0) {
                emitter.send(SseEmitter.event().comment("keep-alive"));
                lastWrite = System.nanoTime();
                continue;
            }
            var signal = queue.poll(Math.min(untilExpiry, untilHeartbeat), TimeUnit.NANOSECONDS);
            if (signal != null && send(signal)) {
                lastWrite = System.nanoTime();
            }
        }
    }

    // shortcut: one indexed lookup per open stream per notification, carry the audience in the signal
    // when a replica holds thousands of streams
    private boolean send(Signal signal) throws IOException {
        switch (signal) {
            case Control.SYNC -> send("sync", Map.of("unread", queries.unreadCount(user)));
            case Control.WAKE -> {
                return false;
            }
            case Stored(var id) -> {
                var visible = queries.find(user, id);
                if (visible.isEmpty()) {
                    return false;
                }
                send("notification", visible.get());
            }
        }
        return true;
    }

    private void send(String name, Object data) throws IOException {
        emitter.send(SseEmitter.event().name(name).data(data, MediaType.APPLICATION_JSON));
    }
}
