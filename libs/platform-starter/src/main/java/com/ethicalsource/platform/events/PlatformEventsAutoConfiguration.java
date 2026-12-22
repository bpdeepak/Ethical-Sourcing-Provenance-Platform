package com.ethicalsource.platform.events;

import io.micrometer.core.instrument.MeterRegistry;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnClass;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.kafka.annotation.EnableKafkaRetryTopic;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.kafka.retrytopic.RetryTopicSchedulerWrapper;
import org.springframework.scheduling.concurrent.ThreadPoolTaskScheduler;

@AutoConfiguration
@ConditionalOnClass(KafkaTemplate.class)
@EnableKafkaRetryTopic
@EnableConfigurationProperties(EventConsumerProperties.class)
public class PlatformEventsAutoConfiguration {

    @Bean
    @ConditionalOnMissingBean
    RetryTopicsFactory retryTopicsFactory(EventConsumerProperties properties,
            @Value("${ESP_KAFKA_REPLICATION_FACTOR:1}") short replicationFactor) {
        return new RetryTopicsFactory(properties, replicationFactor);
    }

    // a dedicated wrapper keeps retry scheduling off the application's own TaskScheduler
    @Bean
    @ConditionalOnMissingBean
    RetryTopicSchedulerWrapper retryTopicSchedulerWrapper() {
        ThreadPoolTaskScheduler scheduler = new ThreadPoolTaskScheduler();
        scheduler.setThreadNamePrefix("esp-retry-topic-");
        return new RetryTopicSchedulerWrapper(scheduler);
    }

    @Bean(RetryTopicsFactory.DLT_HANDLER_BEAN)
    @ConditionalOnMissingBean(name = RetryTopicsFactory.DLT_HANDLER_BEAN)
    DeadLetterRecorder deadLetterRecorder(MeterRegistry meters) {
        return new DeadLetterRecorder(meters);
    }
}
