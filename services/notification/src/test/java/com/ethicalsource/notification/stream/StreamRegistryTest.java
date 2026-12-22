package com.ethicalsource.notification.stream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.ethicalsource.notification.inbox.InboxQueries;
import com.ethicalsource.notification.inbox.NotificationKind;
import com.ethicalsource.notification.inbox.NotificationResponse;
import com.ethicalsource.platform.security.CurrentUser;
import com.ethicalsource.platform.security.Role;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import java.io.IOException;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.stream.Collectors;
import org.awaitility.Awaitility;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.dao.QueryTimeoutException;
import org.springframework.web.servlet.mvc.method.annotation.ResponseBodyEmitter.DataWithMediaType;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

class StreamRegistryTest {

    private static final int LIMIT = 5;
    private static final int QUEUE = 100;

    private final InboxQueries queries = mock();
    private final SimpleMeterRegistry meters = new SimpleMeterRegistry();
    private final StreamRegistry registry =
            new StreamRegistry(queries, Clock.systemUTC(), meters, Duration.ofSeconds(15), LIMIT, QUEUE);

    @BeforeEach
    void everyIdIsVisible() {
        when(queries.find(any(), any())).thenAnswer(call -> Optional.of(new NotificationResponse(call.getArgument(1),
                NotificationKind.ALERT_RAISED, null, "title", "body", "alert", "A-1", null,
                Instant.EPOCH, Instant.EPOCH, false)));
    }

    @Test
    void aClientThatNeverReadsIsClosedWithoutDelayingAnother() {
        var stuck = new FakeClient();
        stuck.reads = new CountDownLatch(1);
        var healthy = new FakeClient();
        open("stuck", stuck);
        open("healthy", healthy);
        await(() -> stuck.sending.get() == 1 && healthy.sent.size() == 1);

        for (int i = 0; i <= QUEUE; i++) {
            registry.notificationStored(UUID.randomUUID());
            int expected = i + 2;
            await(() -> healthy.sent.size() == expected);
        }
        stuck.reads.countDown();

        await(() -> stuck.completed.get() == 1);
        assertThat(stuck.sent).as("queued events are dropped, the next sync covers them").hasSize(1);
        assertThat(healthy.completed).hasValue(0);
        await(() -> openStreams() == 1);
    }

    @Test
    void parallelOpensNeverPassTheLimit() {
        var refused = new AtomicInteger();
        var accepted = new AtomicInteger();
        try (var pool = Executors.newVirtualThreadPerTaskExecutor()) {
            for (int i = 0; i < 50; i++) {
                pool.submit(() -> {
                    try {
                        open("user-1", new FakeClient());
                        accepted.incrementAndGet();
                    } catch (TooManyStreamsException e) {
                        refused.incrementAndGet();
                    }
                });
            }
        }

        assertThat(accepted).hasValue(LIMIT);
        assertThat(refused).hasValue(50 - LIMIT);
        open("user-2", new FakeClient());
        assertThat(openStreams()).isEqualTo(LIMIT + 1);
    }

    @Test
    void everyEndingFreesExactlyOneSlot() {
        var lost = new FakeClient();
        lost.failure = new IOException("Broken pipe");
        open("user-1", lost);
        await(() -> openStreams() == 0);
        assertThat(lost.completed).as("the container ends a request whose client is gone").hasValue(0);

        registry.open(user("user-1"), Instant.now().minusSeconds(1), new FakeClient());
        await(() -> openStreams() == 0);

        for (int i = 0; i < LIMIT; i++) {
            open("user-1", new FakeClient());
        }
        assertThatThrownBy(() -> open("user-1", new FakeClient())).isInstanceOf(TooManyStreamsException.class);
        assertThat(openStreams()).isEqualTo(LIMIT);
    }

    @Test
    void aFailedQueryEndsTheStreamSoTheClientReconnects() {
        when(queries.unreadCount(any())).thenThrow(new QueryTimeoutException("no connection"));
        var client = new FakeClient();

        open("user-1", client);

        await(() -> client.completed.get() == 1 && openStreams() == 0);
    }

    @Test
    void heartbeatIsSentWhileOnlyInvisibleNotificationsArrive() {
        when(queries.find(any(), any())).thenReturn(Optional.empty());
        var quick = new StreamRegistry(queries, Clock.systemUTC(), new SimpleMeterRegistry(),
                Duration.ofMillis(50), LIMIT, QUEUE);
        var client = new FakeClient();
        quick.open(user("user-1"), Instant.now().plusSeconds(60), client);

        await(() -> {
            quick.notificationStored(UUID.randomUUID());
            return client.sent.stream().filter(e -> e.startsWith(":")).count() >= 2;
        });
    }

    @Test
    void closeAllEndsOpenAndLateStreamsUntilReopened() {
        var client = new FakeClient();
        open("user-1", client);
        await(() -> client.sent.size() == 1);

        registry.closeAll();
        await(() -> client.completed.get() == 1);
        var late = new FakeClient();
        open("user-1", late);
        await(() -> late.completed.get() == 1);

        registry.reopen();
        var next = new FakeClient();
        open("user-1", next);
        await(() -> next.sent.size() == 1);
        assertThat(next.completed).hasValue(0);
    }

    private void open(String userId, SseEmitter emitter) {
        registry.open(user(userId), Instant.now().plusSeconds(60), emitter);
    }

    private double openStreams() {
        return meters.get("esp.notifications.streams").gauge().value();
    }

    private static CurrentUser user(String id) {
        return new CurrentUser(id, Set.of(Role.OFFICER), null);
    }

    private static void await(Callable<Boolean> condition) {
        Awaitility.await().atMost(Duration.ofSeconds(10)).pollInterval(Duration.ofMillis(2)).until(condition);
    }

    private static final class FakeClient extends SseEmitter {

        final List<String> sent = new CopyOnWriteArrayList<>();
        final AtomicInteger sending = new AtomicInteger();
        final AtomicInteger completed = new AtomicInteger();
        CountDownLatch reads = new CountDownLatch(0);
        IOException failure;

        @Override
        public void send(SseEventBuilder event) throws IOException {
            sending.incrementAndGet();
            try {
                reads.await();
            } catch (InterruptedException e) {
                throw new IOException(e);
            }
            if (failure != null) {
                throw failure;
            }
            sent.add(event.build().stream().map(DataWithMediaType::getData).map(String::valueOf)
                    .collect(Collectors.joining()));
        }

        @Override
        public void complete() {
            completed.incrementAndGet();
        }
    }
}
