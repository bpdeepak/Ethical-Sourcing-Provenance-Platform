package com.ethicalsource.supplier.trust;

import com.ethicalsource.contracts.EventTypes;
import com.ethicalsource.platform.events.EnvelopeParser;
import com.ethicalsource.platform.events.IncomingEvent;
import com.ethicalsource.platform.events.PoisonEventException;
import com.ethicalsource.platform.events.RetryTopicsFactory;
import com.ethicalsource.supplier.supplier.TrustInput.AuditClosedInput;
import com.ethicalsource.supplier.supplier.TrustInput.RuleViolatedInput;
import java.nio.charset.StandardCharsets;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.annotation.Bean;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.kafka.retrytopic.RetryTopicConfiguration;
import org.springframework.stereotype.Component;
import tools.jackson.databind.JsonNode;

/** Consumes compliance facts and turns them into trust adjustments; supplier owns the score and the policy. */
@Component
class ComplianceEventsListener {

    static final String TOPIC = "compliance.events.v1";
    static final String GROUP = "supplier-service";

    private static final Logger log = LoggerFactory.getLogger(ComplianceEventsListener.class);

    private final TrustScoreService service;

    ComplianceEventsListener(TrustScoreService service) {
        this.service = service;
    }

    @Bean
    static RetryTopicConfiguration complianceRetryTopics(RetryTopicsFactory factory,
            KafkaTemplate<Object, Object> template) {
        return factory.forTopic(template, TOPIC, GROUP);
    }

    @KafkaListener(topics = TOPIC, groupId = GROUP)
    // The app's Kafka consumer defaults deliver values as bytes
    void on(ConsumerRecord<String, byte[]> record) {
        if (record.value() == null) {
            throw new PoisonEventException("Record " + record.topic() + "@" + record.offset() + " has no value");
        }
        IncomingEvent event = EnvelopeParser.parse(new String(record.value(), StandardCharsets.UTF_8));
        JsonNode payload = event.payload();
        switch (event.type()) {
            case EventTypes.AUDIT_CLOSED -> {
                JsonNode findings = payload.get("findings");
                var input = new AuditClosedInput(payload.get("outcome").asString(), findings.get("minor").asInt(),
                        findings.get("major").asInt(), findings.get("critical").asInt());
                service.apply(payload.get("supplierId").asString(), input, "Audit " + payload.get("standard").asString() + " closed "
                        + input.outcome(), event.eventId());
            }
            case EventTypes.RULE_VIOLATED -> {
                var input = new RuleViolatedInput(payload.get("severity").asString(),
                        payload.get("affectsTrust").asBoolean());
                service.apply(payload.get("supplierId").asString(), input, "Rule " + payload.get("ruleType").asString() + " violated ("
                        + input.severity() + ")", event.eventId());
            }
            default -> log.debug("Ignoring {} event {}", event.type(), event.eventId());
        }
    }
}
