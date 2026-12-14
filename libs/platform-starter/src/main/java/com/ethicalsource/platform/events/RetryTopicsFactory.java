package com.ethicalsource.platform.events;

import com.ethicalsource.platform.web.NotFoundException;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.kafka.retrytopic.RetryTopicConfiguration;
import org.springframework.kafka.retrytopic.RetryTopicConfigurationBuilder;

/** Builds the non-blocking retry/DLT topology: {@code <topic>.<group>-retry-<n>} and {@code <topic>.<group>-dlt}. */
public class RetryTopicsFactory {

    static final String DLT_HANDLER_BEAN = "deadLetterRecorder";
    private static final int PARTITIONS = 3;

    private final EventConsumerProperties properties;
    private final short replicationFactor;

    public RetryTopicsFactory(EventConsumerProperties properties, short replicationFactor) {
        this.properties = properties;
        this.replicationFactor = replicationFactor;
    }

    public RetryTopicConfiguration forTopic(KafkaTemplate<?, ?> template, String topic, String group) {
        EventConsumerProperties.Backoff backoff = properties.getBackoff();
        long initial = backoff.getInitial().toMillis();
        // the cap keeps Spring from clamping the later delays; it is never the binding limit
        long cap = (long) (initial * Math.pow(backoff.getMultiplier(), properties.getAttempts()));
        return RetryTopicConfigurationBuilder.newInstance()
                .includeTopic(topic)
                .maxAttempts(properties.getAttempts())
                .exponentialBackoff(initial, backoff.getMultiplier(), cap)
                .retryTopicSuffix("." + group + "-retry")
                .dltSuffix("." + group + "-dlt")
                .suffixTopicsWithIndexValues()
                .notRetryOn(java.util.List.of(PoisonEventException.class, NotFoundException.class))
                .autoCreateTopicsWith(PARTITIONS, replicationFactor)
                .dltHandlerMethod(DLT_HANDLER_BEAN, "record")
                .create(template);
    }
}
