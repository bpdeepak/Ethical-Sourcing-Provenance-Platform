package com.ethicalsource.notification;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;
import java.util.List;
import java.util.UUID;
import org.apache.kafka.common.TopicPartition;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.kafka.core.ConsumerFactory;
import org.springframework.kafka.core.KafkaTemplate;

class KafkaValuesIT extends NotificationIT {

    @Autowired private KafkaTemplate<Object, Object> template;
    @Autowired private ConsumerFactory<Object, Object> consumers;

    @Test
    void valuesStayBytesInBothDirections() {
        var topic = "bytes-" + UUID.randomUUID(); // its own topic, so there is nothing to reset
        var sent = template.send(topic, "k", new byte[] {1, 2, 3}).join().getRecordMetadata();
        var partition = new TopicPartition(topic, sent.partition());

        try (var consumer = consumers.createConsumer(topic, "test")) {
            consumer.assign(List.of(partition));
            consumer.seek(partition, sent.offset());

            assertThat(consumer.poll(Duration.ofSeconds(20)))
                    .singleElement()
                    .satisfies(record -> assertThat(record.value()).isEqualTo(new byte[] {1, 2, 3}));
        }
    }
}
