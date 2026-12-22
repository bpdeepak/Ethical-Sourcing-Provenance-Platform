package com.ethicalsource.platform.events;

import com.ethicalsource.contracts.ContractSchemas;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.jspecify.annotations.Nullable;
import org.springframework.core.io.ClassPathResource;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.json.JsonMapper;

/** Parses and contract-validates event envelopes; anything invalid is a {@link PoisonEventException}. */
public final class EnvelopeParser {

    private static final ObjectMapper MAPPER = JsonMapper.builder().build();

    private EnvelopeParser() {}

    public static IncomingEvent parse(@Nullable String json) {
        if (json == null) {
            throw new PoisonEventException("Event has no value");
        }
        JsonNode envelope;
        try {
            envelope = MAPPER.readTree(json);
        } catch (JacksonException e) {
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
        // a record that fails to parse once fails every time, so nothing here may look retryable
        try {
            return validated(envelope, type.asString(), version.asInt());
        } catch (PoisonEventException e) {
            throw e;
        } catch (RuntimeException e) {
            throw new PoisonEventException("Event cannot be read: " + e.getMessage(), e);
        }
    }

    private static IncomingEvent validated(JsonNode envelope, String type, int version) {
        if (!knows(type, version)) {
            throw new PoisonEventException("Unknown event " + type + " v" + version);
        }
        List<String> errors = ContractSchemas.validate(type, version, envelope);
        if (!errors.isEmpty()) {
            throw new PoisonEventException("Event violates its contract: " + String.join("; ", errors));
        }
        return new IncomingEvent(
                UUID.fromString(envelope.get("eventId").asString()),
                type,
                version,
                Instant.parse(envelope.get("occurredAt").asString()),
                envelope.get("subject").asString(),
                envelope.get("payload"));
    }

    public static boolean knows(String type, int version) {
        // the type comes off the wire: a slash would reach outside the schema folder
        return !type.contains("/") && new ClassPathResource("schemas/" + type + ".v" + version + ".json").exists();
    }
}
