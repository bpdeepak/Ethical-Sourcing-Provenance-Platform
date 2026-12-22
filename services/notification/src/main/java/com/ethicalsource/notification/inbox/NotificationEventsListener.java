package com.ethicalsource.notification.inbox;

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
import org.springframework.transaction.annotation.Transactional;

/** Stores every notification one event leads to, all in one transaction. */
@Component
class NotificationEventsListener {

    static final String COMPLIANCE_TOPIC = "compliance.events.v1";
    static final String SUPPLIER_TOPIC = "supplier.events.v1";
    static final String GROUP = "notification-service";

    private final NotificationStore store;

    NotificationEventsListener(NotificationStore store) {
        this.store = store;
    }

    @Bean
    static RetryTopicConfiguration complianceRetryTopics(RetryTopicsFactory factory,
            KafkaTemplate<Object, Object> template) {
        return factory.forTopic(template, COMPLIANCE_TOPIC, GROUP);
    }

    @Bean
    static RetryTopicConfiguration supplierRetryTopics(RetryTopicsFactory factory,
            KafkaTemplate<Object, Object> template) {
        return factory.forTopic(template, SUPPLIER_TOPIC, GROUP);
    }

    @Transactional
    @KafkaListener(topics = COMPLIANCE_TOPIC, groupId = GROUP)
    void onCompliance(ConsumerRecord<String, byte[]> record) {
        store(record);
    }

    @Transactional
    @KafkaListener(topics = SUPPLIER_TOPIC, groupId = GROUP)
    void onSupplier(ConsumerRecord<String, byte[]> record) {
        store(record);
    }

    private void store(ConsumerRecord<String, byte[]> record) {
        if (record.value() == null) {
            throw new PoisonEventException("Record " + record.topic() + "@" + record.offset() + " has no value");
        }
        var event = EnvelopeParser.parse(new String(record.value(), StandardCharsets.UTF_8));
        NotificationCatalogue.from(event).forEach(store::add);
    }
}
