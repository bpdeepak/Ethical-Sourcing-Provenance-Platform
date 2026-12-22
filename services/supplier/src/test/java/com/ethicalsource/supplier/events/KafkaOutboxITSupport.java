package com.ethicalsource.supplier.events;

import com.ethicalsource.supplier.SupplierTestSupport;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.apache.kafka.clients.consumer.ConsumerConfig;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.apache.kafka.clients.consumer.KafkaConsumer;
import org.apache.kafka.common.serialization.StringDeserializer;
import org.testcontainers.kafka.KafkaContainer;

/** Shared helpers for ITs that drive the supplier API and read the resulting Kafka records. */
public abstract class KafkaOutboxITSupport extends SupplierTestSupport {

    static final String TOPIC = "supplier.events.v1";
    public static final String KAFKA_IMAGE = "apache/kafka:4.4.0";

    /** Reads from the start of the topic until {@code count} records with the given key were seen. */
    public static List<ConsumerRecord<String, String>> consume(KafkaContainer kafka, String key, int count,
            Duration timeout) {
        return consume(kafka, TOPIC, key, count, timeout);
    }

    public static List<ConsumerRecord<String, String>> consume(KafkaContainer kafka, String topic, String key,
            int count, Duration timeout) {
        var props = Map.<String, Object>of(
                ConsumerConfig.BOOTSTRAP_SERVERS_CONFIG, kafka.getBootstrapServers(),
                ConsumerConfig.GROUP_ID_CONFIG, "it-" + UUID.randomUUID(),
                ConsumerConfig.AUTO_OFFSET_RESET_CONFIG, "earliest",
                ConsumerConfig.KEY_DESERIALIZER_CLASS_CONFIG, StringDeserializer.class,
                ConsumerConfig.VALUE_DESERIALIZER_CLASS_CONFIG, StringDeserializer.class);
        var found = new ArrayList<ConsumerRecord<String, String>>();
        long deadline = System.nanoTime() + timeout.toNanos();
        try (var consumer = new KafkaConsumer<String, String>(props)) {
            consumer.subscribe(List.of(topic));
            while (found.size() < count && System.nanoTime() < deadline) {
                consumer.poll(Duration.ofMillis(500)).forEach(r -> {
                    if (key.equals(r.key())) {
                        found.add(r);
                    }
                });
            }
        }
        return found;
    }
}
