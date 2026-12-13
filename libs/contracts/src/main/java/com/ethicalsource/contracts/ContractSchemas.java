package com.ethicalsource.contracts;

import com.networknt.schema.dialect.Dialects;
import com.networknt.schema.Error;
import com.networknt.schema.OutputFormat;
import com.networknt.schema.Schema;
import com.networknt.schema.SchemaLocation;
import com.networknt.schema.SchemaRegistry;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import tools.jackson.databind.JsonNode;

/** Validates event envelopes and payloads against the versioned JSON Schemas on the classpath. */
public final class ContractSchemas {

    private static final String BASE = "classpath:schemas/";
    private static final SchemaRegistry REGISTRY = SchemaRegistry.withDialect(Dialects.getDraft202012());
    private static final Map<String, Schema> CACHE = new ConcurrentHashMap<>();

    private ContractSchemas() {}

    /** Returns error messages for the envelope and its payload; empty when valid. */
    public static List<String> validate(String type, int version, JsonNode envelope) {
        Schema payloadSchema = load(type + ".v" + version + ".json", true);
        Schema envelopeSchema = load("envelope.v1.json", false);

        List<String> errors = messages(check(envelopeSchema, envelope));
        JsonNode actualType = envelope.get("type");
        if (actualType == null || !type.equals(actualType.asString())) {
            errors.add("type: expected " + type + " but was " + (actualType == null ? "missing" : actualType.asString()));
        }
        JsonNode actualVersion = envelope.get("version");
        if (actualVersion == null || !actualVersion.isInt() || actualVersion.asInt() != version) {
            errors.add("version: expected " + version + " but was " + (actualVersion == null ? "missing" : actualVersion));
        }
        JsonNode payload = envelope.get("payload");
        if (payload != null && payload.isObject()) {
            messages(check(payloadSchema, payload)).stream().map(m -> "payload: " + m).forEach(errors::add);
        }
        return errors;
    }

    // 2020-12 treats format as an annotation unless assertions are switched on
    private static List<Error> check(Schema schema, JsonNode node) {
        return schema.validate(node, OutputFormat.DEFAULT,
                ctx -> ctx.executionConfig(cfg -> cfg.formatAssertionsEnabled(true)));
    }

    private static List<String> messages(List<Error> errors) {
        return new ArrayList<>(errors.stream().map(e -> e.getInstanceLocation() + ": " + e.getMessage()).toList());
    }

    private static Schema load(String file, boolean unknownIsCallerError) {
        try {
            return CACHE.computeIfAbsent(file, f -> {
                Schema schema = REGISTRY.getSchema(SchemaLocation.of(BASE + f));
                schema.initializeValidators();
                return schema;
            });
        } catch (RuntimeException e) {
            if (unknownIsCallerError) {
                throw new IllegalArgumentException("No contract schema " + file, e);
            }
            throw e;
        }
    }
}
