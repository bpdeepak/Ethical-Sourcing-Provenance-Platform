package com.ethicalsource.compliance.events;

import com.ethicalsource.contracts.EventEnvelope;
import io.micrometer.tracing.Tracer;
import java.util.Map;
import org.apache.kafka.clients.admin.NewTopic;
import org.apache.kafka.common.config.TopicConfig;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.kafka.config.TopicBuilder;
import org.springframework.modulith.events.EventExternalizationConfiguration;

@Configuration(proxyBeanMethods = false)
class EventsConfig {

    static final String TOPIC = "compliance.events.v1";
    static final String ACTIONS_TOPIC = "actions.events.v1";
    static final String EVENT_TYPE_HEADER = "esp-event-type";

    @Bean
    EnvelopeMapper envelopeMapper(ObjectProvider<Tracer> tracer) {
        return new EnvelopeMapper(tracer::getIfAvailable);
    }

    @Bean
    EventExternalizationConfiguration eventExternalizationConfiguration(EnvelopeMapper mapper) {
        return EventExternalizationConfiguration.externalizing()
                .select(EventExternalizationConfiguration.annotatedAsExternalized())
                .mapping(Object.class, mapper::toEnvelope)
                // headers are computed from the already-mapped envelope, not the domain event
                .headers(payload -> payload instanceof EventEnvelope<?> envelope
                        ? Map.of(EVENT_TYPE_HEADER, envelope.type())
                        : Map.of())
                .build();
    }

    @Bean
    NewTopic complianceEvents(@Value("${ESP_KAFKA_REPLICATION_FACTOR:1}") short replicationFactor) {
        return TopicBuilder.name(TOPIC).partitions(3).replicas(replicationFactor)
                .config(TopicConfig.RETENTION_MS_CONFIG, "-1").build();
    }

    // Declared by every service that records actions, with identical settings
    @Bean
    NewTopic actionEvents(@Value("${ESP_KAFKA_REPLICATION_FACTOR:1}") short replicationFactor) {
        return TopicBuilder.name(ACTIONS_TOPIC).partitions(3).replicas(replicationFactor)
                .config(TopicConfig.RETENTION_MS_CONFIG, "-1").build();
    }
}
