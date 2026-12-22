package com.ethicalsource.compliance.audits;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.ethicalsource.compliance.ComplianceIT;
import com.ethicalsource.compliance.directory.AuditorDirectory;
import java.time.Duration;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.apache.kafka.clients.consumer.ConsumerConfig;
import org.apache.kafka.clients.consumer.KafkaConsumer;
import org.apache.kafka.common.serialization.StringDeserializer;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.MediaType;
import tools.jackson.databind.JsonNode;

abstract class AuditIT extends ComplianceIT {

    static final String AUDITS = "/api/compliance/audits";
    static final String FINDING = "{\"category\":\"OTHER\",\"severity\":\"MINOR\",\"description\":\"d\"}";
    static final String PROBLEM = "https://errors.ethicalsource.dev/";

    @Autowired AuditorDirectory directory;
    @Value("${spring.kafka.bootstrap-servers}") String bootstrap;

    String auditorId() {
        return directory.list().stream().filter(a -> a.username().equals("auditor@demo.esp")).findFirst()
                .orElseThrow().id();
    }

    void supplierView(String id, String status) {
        jdbc.sql("INSERT INTO supplier_view (supplier_id, name, status) VALUES (:id, 'Acme Mill', :status)")
                .param("id", id).param("status", status).update();
    }

    String scheduleBody(String supplierId, String auditorId, LocalDate due) {
        return """
                {"supplierId":"%s","standard":"SMETA","scope":"Labour practices","auditorId":"%s","dueDate":"%s"}"""
                .formatted(supplierId, auditorId, due);
    }

    String schedule(String supplierId) throws Exception {
        var body = mvc.perform(post(AUDITS).with(officer()).contentType(MediaType.APPLICATION_JSON)
                .content(scheduleBody(supplierId, auditorId(), LocalDate.now().plusDays(7))))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        return json.readTree(body).get("id").asString();
    }

    List<JsonNode> eventsOfType(String type) {
        var props = Map.<String, Object>of(
                ConsumerConfig.BOOTSTRAP_SERVERS_CONFIG, bootstrap,
                ConsumerConfig.GROUP_ID_CONFIG, "it-" + UUID.randomUUID(),
                ConsumerConfig.AUTO_OFFSET_RESET_CONFIG, "earliest",
                ConsumerConfig.KEY_DESERIALIZER_CLASS_CONFIG, StringDeserializer.class,
                ConsumerConfig.VALUE_DESERIALIZER_CLASS_CONFIG, StringDeserializer.class);
        var found = new ArrayList<JsonNode>();
        try (var consumer = new KafkaConsumer<String, String>(props)) {
            consumer.subscribe(List.of("compliance.events.v1"));
            for (int i = 0; i < 4; i++) {
                for (var r : consumer.poll(Duration.ofMillis(500))) {
                    var node = json.readTree(r.value());
                    if (type.equals(node.get("type").asString())) {
                        found.add(node);
                    }
                }
            }
        }
        return found;
    }
}
