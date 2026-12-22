package com.ethicalsource.platform.events;

import com.ethicalsource.contracts.ContractSchemas;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.springframework.core.io.ClassPathResource;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.json.JsonMapper;

/** Parses and contract-validates event envelopes; anything invalid is a {@link PoisonEventException}. */
public final class EnvelopeParser {

    private static final ObjectMapper MAPPER = JsonMapper.builder().build();

    private EnvelopeParser() {}

    public static IncomingEvent parse(String json) {
        JsonNode envelope;
        try {
            envelope = MAPPER.readTree(json);
        } catch (JacksonException | NullPointerException e) {
            throw new PoisonEventException("Event is not valid JSON", e);
        }
        if (envelope == null || !envelope.isObject()) {
            throw new PoisonEventException("Event is not a JSON object");
        }
        JsonNode type = envelope.get("type");
        JsonNode version = envelope.get("version");
        if (type == null || !type.isString() || version == null || !version.isInt()) {
            throw new PoisonEventException("Event has no usable type/version");
        }
        if (!knows(type.asString(), version.asInt())) {
            throw new PoisonEventException("Unknown event " + type.asString() + " v" + version.asInt());
        }
        List<String> errors = ContractSchemas.validate(type.asString(), version.asInt(), envelope);
        if (!errors.isEmpty()) {
            throw new PoisonEventException("Event violates its contract: " + String.join("; ", errors));
        }
        return new IncomingEvent(
                UUID.fromString(envelope.get("eventId").asString()),
                type.asString(),
                version.asInt(),
                Instant.parse(envelope.get("occurredAt").asString()),
                envelope.get("subject").asString(),
                envelope.get("payload"));
    }

    public static boolean knows(String type, int version) {
        return new ClassPathResource("schemas/" + type + ".v" + version + ".json").exists();
    }
}
