package com.ethicalsource.platform.events;

import io.micrometer.core.instrument.MeterRegistry;
import java.nio.charset.StandardCharsets;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.apache.kafka.common.header.Header;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.kafka.support.KafkaHeaders;

/** DLT handler: logs the dead letter and counts it per original topic, group and event type. */
public class DeadLetterRecorder {

    static final String EVENT_TYPE_HEADER = "esp-event-type";
    private static final Logger log = LoggerFactory.getLogger(DeadLetterRecorder.class);

    private final MeterRegistry meters;

    public DeadLetterRecorder(MeterRegistry meters) {
        this.meters = meters;
    }

    public void record(ConsumerRecord<?, ?> record) {
        String type = headerText(record, EVENT_TYPE_HEADER, "unknown");
        String group = headerText(record, KafkaHeaders.DLT_ORIGINAL_CONSUMER_GROUP, "unknown");
        String topic = originalTopic(record.topic(), group);
        String exception = headerText(record, KafkaHeaders.EXCEPTION_FQCN, "unknown")
                + ": " + headerText(record, KafkaHeaders.EXCEPTION_MESSAGE, "");
        log.error("Dead-lettered event key={} type={} topic={} group={} cause={}",
                record.key(), type, topic, group, exception);
        meters.counter("esp.events.dead_lettered", "topic", topic, "group", group, "type", type).increment();
    }

    // the DLT name is <topic>.<group>-dlt; the original-topic header may point at a retry topic instead
    private static String originalTopic(String dltTopic, String group) {
        String suffix = "." + group + "-dlt";
        return dltTopic.endsWith(suffix) ? dltTopic.substring(0, dltTopic.length() - suffix.length()) : dltTopic;
    }

    private static String headerText(ConsumerRecord<?, ?> record, String name, String fallback) {
        Header header = record.headers().lastHeader(name);
        return header == null || header.value() == null
                ? fallback
                : new String(header.value(), StandardCharsets.UTF_8);
    }
}
