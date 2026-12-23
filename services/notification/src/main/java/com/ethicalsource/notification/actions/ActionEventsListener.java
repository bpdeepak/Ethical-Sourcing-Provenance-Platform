package com.ethicalsource.notification.actions;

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

/** Writes every recorded action to the log. */
@Component
class ActionEventsListener {

    // No NewTopic here: supplier and compliance own the topic and reapply its retention if we create it first
    static final String TOPIC = "actions.events.v1";
    static final String GROUP = "notification-service";

    private final ActionLog log;

    ActionEventsListener(ActionLog log) {
        this.log = log;
    }

    @Bean
    static RetryTopicConfiguration actionRetryTopics(RetryTopicsFactory factory,
            KafkaTemplate<Object, Object> template) {
        return factory.forTopic(template, TOPIC, GROUP);
    }

    @KafkaListener(topics = TOPIC, groupId = GROUP)
    void on(ConsumerRecord<String, byte[]> record) {
        if (record.value() == null) {
            throw new PoisonEventException("Record " + record.topic() + "@" + record.offset() + " has no value");
        }
        var event = EnvelopeParser.parse(new String(record.value(), StandardCharsets.UTF_8));
        if (event.type().equals("actions.ActionRecorded")) {
            log.add(event);
        }
    }
}
