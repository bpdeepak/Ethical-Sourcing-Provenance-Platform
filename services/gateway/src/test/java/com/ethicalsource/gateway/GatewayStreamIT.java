package com.ethicalsource.gateway;

import static org.assertj.core.api.Assertions.assertThat;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.UncheckedIOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.net.http.HttpResponse.BodyHandlers;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class GatewayStreamIT {

    private static final String EVENT = "event: sync";
    // WireMock sends whole bodies only, so the open streams need a hand-written upstream.
    private static final HttpServer UPSTREAM = startUpstream();
    private static final AtomicInteger REFUSALS = new AtomicInteger();
    private static volatile CountDownLatch streamsMayEnd;
    private static volatile CountDownLatch upstreamLostItsReader;

    @LocalServerPort int port;
    private HttpClient client;

    @DynamicPropertySource
    static void infra(DynamicPropertyRegistry registry) {
        GatewayTestInfra.register(registry);
        registry.add("esp.routes.notification-url", () -> "http://localhost:" + UPSTREAM.getAddress().getPort());
    }

    @BeforeEach
    void open() {
        streamsMayEnd = new CountDownLatch(1);
        upstreamLostItsReader = new CountDownLatch(1);
        client = HttpClient.newHttpClient();
    }

    @AfterEach
    void close() {
        streamsMayEnd.countDown();
        client.shutdownNow();
    }

    @Test
    void eventsArriveWhileTheUpstreamResponseIsStillOpen() throws Exception {
        var stream = openStream();

        assertThat(stream.headers().firstValue("Content-Type")).hasValue("text/event-stream");
        assertThat(firstLine(stream)).isEqualTo(EVENT);
    }

    @Test
    void openStreamsDoNotStarveRequests() throws Exception {
        var streams = new ArrayList<HttpResponse<InputStream>>();
        for (int i = 0; i < 10; i++) {
            streams.add(openStream());
        }

        var ordinary = send("/api/notifications/unread-count", Duration.ofSeconds(2), BodyHandlers.ofString());
        assertThat(ordinary.body()).isEqualTo("{}");
        for (var stream : streams) {
            assertThat(firstLine(stream)).isEqualTo(EVENT);
        }
    }

    @Test
    void aClosedClientEndsTheUpstreamStream() throws Exception {
        var stream = send("/api/notifications/heartbeats", Duration.ofSeconds(10), BodyHandlers.ofInputStream());
        assertThat(firstLine(stream)).isEqualTo(EVENT);

        stream.body().close();

        assertThat(upstreamLostItsReader.await(5, TimeUnit.SECONDS)).isTrue();
    }

    @ParameterizedTest
    @ValueSource(ints = {429, 503})
    void aRefusalIsPassedOnInsteadOfRetried(int status) throws Exception {
        REFUSALS.set(0);

        var refused = send("/api/notifications/refused/" + status, Duration.ofSeconds(10), BodyHandlers.discarding());

        assertThat(refused.statusCode()).isEqualTo(status);
        assertThat(refused.headers().firstValue("Retry-After")).hasValue("30");
        assertThat(REFUSALS).hasValue(1);
    }

    // Long enough for the cold first request, which also fetches the signing keys.
    private HttpResponse<InputStream> openStream() throws Exception {
        return send("/api/notifications/stream", Duration.ofSeconds(10), BodyHandlers.ofInputStream());
    }

    private <T> HttpResponse<T> send(String path, Duration timeout, HttpResponse.BodyHandler<T> body)
            throws Exception {
        var request = HttpRequest.newBuilder(URI.create("http://localhost:" + port + path))
                .header("Authorization", "Bearer " + GatewayTestInfra.token("user-" + UUID.randomUUID()))
                .timeout(timeout)
                .build();
        return client.send(request, body);
    }

    private static String firstLine(HttpResponse<InputStream> stream) throws Exception {
        var reader = new BufferedReader(new InputStreamReader(stream.body(), StandardCharsets.UTF_8));
        return CompletableFuture.supplyAsync(() -> reader.lines().findFirst().orElseThrow()).get(2, TimeUnit.SECONDS);
    }

    private static HttpServer startUpstream() {
        try {
            var server = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
            server.setExecutor(Executors.newVirtualThreadPerTaskExecutor());
            server.createContext("/api/notifications/stream", GatewayStreamIT::streamUntilReleased);
            server.createContext("/api/notifications/unread-count", exchange -> {
                exchange.sendResponseHeaders(200, 2);
                exchange.getResponseBody().write("{}".getBytes(StandardCharsets.UTF_8));
                exchange.close();
            });
            server.createContext("/api/notifications/heartbeats", GatewayStreamIT::streamUntilReaderLeaves);
            server.createContext("/api/notifications/refused", exchange -> {
                REFUSALS.incrementAndGet();
                exchange.getResponseHeaders().set("Retry-After", "30");
                var path = exchange.getRequestURI().getPath();
                exchange.sendResponseHeaders(Integer.parseInt(path.substring(path.lastIndexOf('/') + 1)), -1);
                exchange.close();
            });
            server.start();
            return server;
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    private static void streamUntilReleased(HttpExchange exchange) throws IOException {
        exchange.getResponseHeaders().set("Content-Type", "text/event-stream");
        exchange.sendResponseHeaders(200, 0);
        var body = exchange.getResponseBody();
        body.write((EVENT + "\n\n").getBytes(StandardCharsets.UTF_8));
        body.flush();
        try {
            streamsMayEnd.await();
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
        exchange.close();
    }

    private static void streamUntilReaderLeaves(HttpExchange exchange) throws IOException {
        exchange.getResponseHeaders().set("Content-Type", "text/event-stream");
        exchange.sendResponseHeaders(200, 0);
        var body = exchange.getResponseBody();
        try {
            while (streamsMayEnd.getCount() > 0) {
                body.write((EVENT + "\n\n").getBytes(StandardCharsets.UTF_8));
                body.flush();
                streamsMayEnd.await(100, TimeUnit.MILLISECONDS);
            }
        } catch (IOException e) {
            upstreamLostItsReader.countDown();
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        } finally {
            exchange.close();
        }
    }
}
