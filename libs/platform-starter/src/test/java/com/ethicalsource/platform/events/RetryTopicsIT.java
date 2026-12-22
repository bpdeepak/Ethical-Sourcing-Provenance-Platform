package com.ethicalsource.platform.events;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

import com.ethicalsource.platform.web.NotFoundException;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicInteger;
import org.apache.kafka.clients.admin.AdminClient;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.autoconfigure.EnableAutoConfiguration;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.kafka.retrytopic.DestinationTopic;
import org.springframework.kafka.retrytopic.RetryTopicConfiguration;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.kafka.KafkaContainer;

@SpringBootTest(classes = RetryTopicsIT.App.class, webEnvironment = SpringBootTest.WebEnvironment.NONE, properties = {
        "esp.events.backoff.initial=10ms",
        "esp.events.backoff.multiplier=2",
        "spring.kafka.consumer.auto-offset-reset=earliest",
        "ESP_OTEL_ENABLED=false"})
class RetryTopicsIT {

    static final String TOPIC = "test.events.v1";
    static final KafkaContainer KAFKA = new KafkaContainer("apache/kafka:4.4.0");

    static {
        KAFKA.start();
    }

    @DynamicPropertySource
    static void properties(DynamicPropertyRegistry registry) {
        registry.add("spring.kafka.bootstrap-servers", KAFKA::getBootstrapServers);
    }

    static final AtomicInteger deliveries = new AtomicInteger();
    static final List<String> dlt = new CopyOnWriteArrayList<>();

    @Autowired KafkaTemplate<Object, Object> template;
    @Autowired MeterRegistry meters;
    @Autowired RetryTopicsFactory factory;

    @Test
    void poisonSkipsRetries() {
        deliveries.set(0);
        template.send(TOPIC, "k", "poison");

        await().atMost(Duration.ofSeconds(60)).until(() -> dlt.contains("poison"));
        assertThat(deliveries.get()).isEqualTo(1);
        await().atMost(Duration.ofSeconds(30)).untilAsserted(() -> assertThat(meters.find("esp.events.dead_lettered")
                .tags("topic", TOPIC, "group", "g1", "type", "unknown").counter())
                .isNotNull().extracting(c -> c.count()).isEqualTo(1.0));
    }

    @Test
    void transientFailureIsRetriedUntilItSucceeds() throws Exception {
        Handler.flakyCalls.set(0);
        template.send(TOPIC, "k", "flaky");

        await().atMost(Duration.ofSeconds(60)).until(() -> Handler.flakyCalls.get() >= 3);
        Thread.sleep(500);
        assertThat(Handler.flakyCalls.get()).isEqualTo(3);
        assertThat(dlt).doesNotContain("flaky");
    }

    @Test
    void groupsGetTheirOwnRetryAndDltTopics() throws Exception {
        try (AdminClient admin = AdminClient.create(Map.of("bootstrap.servers", KAFKA.getBootstrapServers()))) {
            Set<String> topics = admin.listTopics().names().get();
            assertThat(topics).contains(TOPIC + ".g1-retry-0", TOPIC + ".g1-retry-1", TOPIC + ".g1-retry-2",
                    TOPIC + ".g1-dlt");
        }
        List<String> g2 = factory.forTopic(template, TOPIC, "g2").getDestinationTopicProperties().stream()
                .map(DestinationTopic.Properties::suffix).toList();
        assertThat(g2).contains(".g2-retry-0", ".g2-retry-1", ".g2-retry-2", ".g2-dlt");
    }

    @Configuration
    @EnableAutoConfiguration
    static class App {

        @Bean
        MeterRegistry meterRegistry() {
            return new SimpleMeterRegistry();
        }

        @Bean
        RetryTopicConfiguration g1Retry(RetryTopicsFactory factory, KafkaTemplate<Object, Object> template) {
            return factory.forTopic(template, TOPIC, "g1");
        }

        @Bean
        Handler handler() {
            return new Handler();
        }
    }

    static class Handler {
        static final AtomicInteger flakyCalls = new AtomicInteger();

        @KafkaListener(topics = TOPIC, groupId = "g1")
        void on(ConsumerRecord<String, String> record) {
            String value = record.value();
            switch (value) {
                case "poison" -> {
                    deliveries.incrementAndGet();
                    throw new PoisonEventException("bad");
                }
                case "flaky" -> {
                    if (flakyCalls.incrementAndGet() < 3) {
                        throw new IllegalStateException("transient");
                    }
                }
                default -> throw new NotFoundException("n/a");
            }
        }

        @KafkaListener(topics = TOPIC + ".g1-dlt", groupId = "g1-dlt-probe")
        void probe(ConsumerRecord<String, String> record) {
            dlt.add(record.value());
        }
    }
}
