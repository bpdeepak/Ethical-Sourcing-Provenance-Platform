package com.ethicalsource.compliance.events;

import static org.assertj.core.api.Assertions.assertThat;

import com.ethicalsource.compliance.ComplianceIT;
import java.util.List;
import java.util.Map;
import org.apache.kafka.clients.admin.Admin;
import org.apache.kafka.clients.admin.AlterConfigOp;
import org.apache.kafka.clients.admin.AlterConfigOp.OpType;
import org.apache.kafka.clients.admin.ConfigEntry;
import org.apache.kafka.common.config.ConfigResource;
import org.apache.kafka.common.config.ConfigResource.Type;
import org.apache.kafka.common.config.TopicConfig;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.kafka.core.KafkaAdmin;

class TopicRetentionIT extends ComplianceIT {

    private static final String SOURCE = "supplier.events.v1";
    private static final String DLT = "supplier.events.v1.compliance-service-dlt";

    @Autowired KafkaAdmin kafkaAdmin;

    @Test
    void startRepairsTheOwnTopicAndLeavesConsumedTopicsAlone() throws Exception {
        try (var admin = Admin.create(kafkaAdmin.getConfigurationProperties())) {
            // The state a consumer leaves when it starts before the owner and creates the topic
            alter(admin, EventsConfig.TOPIC, OpType.DELETE, "");
            alter(admin, SOURCE, OpType.SET, "-1");
            alter(admin, DLT, OpType.SET, "86400000");
            assertThat(retention(admin, EventsConfig.TOPIC)).isNotEqualTo("-1");

            kafkaAdmin.initialize();

            assertThat(retention(admin, EventsConfig.TOPIC)).isEqualTo("-1");
            assertThat(retention(admin, SOURCE)).isEqualTo("-1");
            assertThat(retention(admin, DLT)).isEqualTo("86400000");
        }
    }

    private static void alter(Admin admin, String topic, OpType op, String value) throws Exception {
        var entry = new ConfigEntry(TopicConfig.RETENTION_MS_CONFIG, value);
        admin.incrementalAlterConfigs(Map.of(new ConfigResource(Type.TOPIC, topic),
                List.of(new AlterConfigOp(entry, op)))).all().get();
    }

    private static String retention(Admin admin, String topic) throws Exception {
        var resource = new ConfigResource(Type.TOPIC, topic);
        return admin.describeConfigs(List.of(resource)).all().get().get(resource)
                .get(TopicConfig.RETENTION_MS_CONFIG).value();
    }
}
