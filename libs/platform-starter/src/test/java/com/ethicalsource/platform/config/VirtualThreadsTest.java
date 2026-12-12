package com.ethicalsource.platform.config;

import static org.assertj.core.api.Assertions.assertThat;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import org.junit.jupiter.api.Test;
import org.springframework.boot.SpringBootConfiguration;
import org.springframework.boot.autoconfigure.EnableAutoConfiguration;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = {
        "esp.security.issuer=http://localhost:8180/realms/esp",
        "esp.security.jwk-set-uri=http://localhost:1/certs",
        "esp.security.public-paths=/thread"})
class VirtualThreadsTest {

    @SpringBootConfiguration
    @EnableAutoConfiguration
    static class TestApp {
        @RestController
        static class Probe {
            @GetMapping("/thread")
            String thread() {
                return Boolean.toString(Thread.currentThread().isVirtual());
            }
        }
    }

    @LocalServerPort
    int port;

    @Test
    void requestsAreHandledOnVirtualThreads() throws Exception {
        var response = HttpClient.newHttpClient().send(
                HttpRequest.newBuilder(URI.create("http://localhost:" + port + "/thread")).build(),
                HttpResponse.BodyHandlers.ofString());

        assertThat(response.body()).isEqualTo("true");
    }
}
