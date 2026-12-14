package com.ethicalsource.compliance.views;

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

/** Entry point for supplier events; the transactional work lives in {@link SupplierViewProjector}. */
@Component
class SupplierEventsListener {

    static final String TOPIC = "supplier.events.v1";
    static final String GROUP = "compliance-service";

    private final SupplierViewProjector projector;

    SupplierEventsListener(SupplierViewProjector projector) {
        this.projector = projector;
    }

    @Bean
    static RetryTopicConfiguration supplierRetryTopics(RetryTopicsFactory factory,
            KafkaTemplate<Object, Object> template) {
        return factory.forTopic(template, TOPIC, GROUP);
    }

    @KafkaListener(topics = TOPIC, groupId = GROUP)
    // The app's Kafka consumer defaults deliver values as bytes
    void on(ConsumerRecord<String, byte[]> record) {
        if (record.value() == null) {
            throw new PoisonEventException("Record " + record.topic() + "@" + record.offset() + " has no value");
        }
        projector.apply(EnvelopeParser.parse(new String(record.value(), StandardCharsets.UTF_8)));
    }
}
