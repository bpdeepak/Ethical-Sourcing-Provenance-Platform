package com.ethicalsource.provenance.events;

import static com.ethicalsource.provenance.asset.AssetFlows.body;
import static com.ethicalsource.provenance.asset.AssetFlows.createBody;
import static com.ethicalsource.provenance.asset.AssetFlows.post;
import static org.assertj.core.api.Assertions.assertThat;

import com.ethicalsource.contracts.ContractSchemas;
import com.ethicalsource.provenance.ProvenanceIT;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;
import org.apache.kafka.clients.consumer.ConsumerConfig;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.apache.kafka.clients.consumer.KafkaConsumer;
import org.apache.kafka.common.serialization.StringDeserializer;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Value;

class LedgerEventsKafkaIT extends ProvenanceIT {

    @Value("${spring.kafka.bootstrap-servers}")
    private String bootstrapServers;

    private static final String TOPIC = "provenance.events.v1";

    @Test
    void createThenShipArriveInOrderKeyedByActorAndMatchTheContract() throws Exception {
        String actor = "SUP-" + ThreadLocalRandom.current().nextInt(900, 1000);
        String receiver = "SUP-" + ThreadLocalRandom.current().nextInt(900, 1000) + "1";
        stubEligible(actor);
        stubEligible(receiver);

        var created = post(mvc, json, supplier(actor), "/api/provenance/assets", createBody(UUID.randomUUID(), 12.5));
        assertThat(created.getResponse().getStatus()).isEqualTo(201);
        var createdBody = body(json, created);
        String assetId = createdBody.get("assets").get(0).get("id").asString();
        String createId = createdBody.get("eventId").asString();
        var shipped = post(mvc, json, supplier(actor), "/api/provenance/assets/" + assetId + "/shipments",
                Map.of("requestId", UUID.randomUUID().toString(), "to", receiver, "siteId",
                        UUID.randomUUID().toString()));
        assertThat(shipped.getResponse().getStatus()).isEqualTo(200);
        String shipId = body(json, shipped).get("eventId").asString();

        var records = consume(actor, 2, Duration.ofSeconds(30));

        assertThat(records).hasSize(2);
        var envelopes = records.stream().map(r -> json.readTree(r.value())).toList();
        assertThat(envelopes).extracting(e -> e.get("eventId").asString()).containsExactly(createId, shipId);
        assertThat(envelopes).extracting(e -> e.get("payload").get("ledgerType").asString())
                .containsExactly("CREATE", "SHIP");
        for (int i = 0; i < records.size(); i++) {
            var envelope = envelopes.get(i);
            assertThat(envelope.get("type").asString()).isEqualTo("provenance.LedgerEventRecorded");
            assertThat(envelope.get("subject").asString()).isEqualTo(actor);
            assertThat(ContractSchemas.validate(envelope.get("type").asString(), 1, envelope)).isEmpty();
            var header = records.get(i).headers().lastHeader("esp-event-type");
            assertThat(new String(header.value(), StandardCharsets.UTF_8)).isEqualTo(envelope.get("type").asString());
        }
    }

    private List<ConsumerRecord<String, String>> consume(String key, int count, Duration timeout) {
        var props = Map.<String, Object>of(
                ConsumerConfig.BOOTSTRAP_SERVERS_CONFIG, bootstrapServers,
                ConsumerConfig.GROUP_ID_CONFIG, "it-" + UUID.randomUUID(),
                ConsumerConfig.AUTO_OFFSET_RESET_CONFIG, "earliest",
                ConsumerConfig.KEY_DESERIALIZER_CLASS_CONFIG, StringDeserializer.class,
                ConsumerConfig.VALUE_DESERIALIZER_CLASS_CONFIG, StringDeserializer.class);
        var found = new ArrayList<ConsumerRecord<String, String>>();
        long deadline = System.nanoTime() + timeout.toNanos();
        try (var consumer = new KafkaConsumer<String, String>(props)) {
            consumer.subscribe(List.of(TOPIC));
            while (found.size() < count && System.nanoTime() < deadline) {
                consumer.poll(Duration.ofMillis(500)).forEach(r -> {
                    if (key.equals(r.key())) {
                        found.add(r);
                    }
                });
            }
        }
        return found;
    }
}
