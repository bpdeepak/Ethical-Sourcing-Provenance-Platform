package com.ethicalsource.compliance.events;

import com.ethicalsource.platform.events.EnvelopeParser;
import com.ethicalsource.platform.events.PoisonEventException;
import com.ethicalsource.platform.events.RetryTopicsFactory;
import java.nio.charset.StandardCharsets;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.springframework.context.annotation.Bean;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.kafka.retrytopic.RetryTopicConfiguration;
import org.springframework.stereotype.Component;

/** Entry point for ledger events; the transactional work lives in {@link ProvenanceEventsProcessor}. */
@Component
class ProvenanceEventsListener {

    static final String TOPIC = "provenance.events.v1";
    static final String GROUP = "compliance-service";

    private final ProvenanceEventsProcessor processor;

    ProvenanceEventsListener(ProvenanceEventsProcessor processor) {
        this.processor = processor;
    }

    @Bean
    static RetryTopicConfiguration provenanceRetryTopics(RetryTopicsFactory factory,
            KafkaTemplate<Object, Object> template) {
        return factory.forTopic(template, TOPIC, GROUP);
    }

    @KafkaListener(topics = TOPIC, groupId = GROUP)
    // The app's Kafka consumer defaults deliver values as bytes
    void on(ConsumerRecord<String, byte[]> record) {
        if (record.value() == null) {
            throw new PoisonEventException("Record " + record.topic() + "@" + record.offset() + " has no value");
        }
        processor.apply(EnvelopeParser.parse(new String(record.value(), StandardCharsets.UTF_8)));
    }
}
