package com.ethicalsource.contracts;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.IOException;
import java.io.InputStream;
import java.lang.reflect.Modifier;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.List;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ObjectNode;

class ContractSchemasTest {

    private static final ObjectMapper MAPPER = JsonMapper.builder().build();

    static Stream<Path> samples() throws IOException {
        try (Stream<Path> files = Files.list(Path.of("src/test/resources/samples"))) {
            return files.filter(p -> p.toString().endsWith(".json")).sorted().toList().stream();
        }
    }

    private static JsonNode read(String name) throws IOException {
        try (InputStream in = ContractSchemasTest.class.getResourceAsStream("/samples/" + name + ".json")) {
            return MAPPER.readTree(in);
        }
    }

    @ParameterizedTest
    @MethodSource("samples")
    void everySampleIsValid(Path sample) throws IOException {
        JsonNode envelope = MAPPER.readTree(Files.readString(sample));

        List<String> errors = ContractSchemas.validate(
                envelope.get("type").asString(), envelope.get("version").asInt(), envelope);

        assertThat(errors).isEmpty();
    }

    @Test
    void everyEventTypeHasASample() throws IOException {
        List<String> sampleNames = samples().map(p -> p.getFileName().toString()).toList();

        assertThat(eventTypes()).allSatisfy(type ->
                assertThat(sampleNames).contains(type.substring(type.indexOf('.') + 1) + ".json"));
    }

    @Test
    void missingEventIdIsReported() throws IOException {
        ObjectNode envelope = (ObjectNode) read("SupplierApproved");
        envelope.remove("eventId");

        List<String> errors = ContractSchemas.validate("supplier.SupplierApproved", 1, envelope);

        assertThat(errors).anyMatch(e -> e.contains("eventId"));
    }

    @Test
    void extraPayloadFieldIsRejected() throws IOException {
        ObjectNode envelope = (ObjectNode) read("SupplierApproved");
        ((ObjectNode) envelope.get("payload")).put("leaked", "x");

        List<String> errors = ContractSchemas.validate("supplier.SupplierApproved", 1, envelope);

        assertThat(errors).anyMatch(e -> e.contains("leaked"));
    }

    @Test
    void invalidPayloadValueIsReported() throws IOException {
        ObjectNode envelope = (ObjectNode) read("TrustScoreChanged");
        ((ObjectNode) envelope.get("payload")).put("cause", "BECAUSE");

        assertThat(ContractSchemas.validate("supplier.TrustScoreChanged", 1, envelope)).isNotEmpty();
    }

    @Test
    void malformedEventIdIsRejected() throws IOException {
        ObjectNode envelope = (ObjectNode) read("SupplierApproved");
        envelope.put("eventId", "not-a-uuid");

        assertThat(ContractSchemas.validate("supplier.SupplierApproved", 1, envelope)).isNotEmpty();
    }

    @Test
    void malformedOccurredAtIsRejected() throws IOException {
        ObjectNode envelope = (ObjectNode) read("SupplierApproved");
        envelope.put("occurredAt", "yesterday");

        assertThat(ContractSchemas.validate("supplier.SupplierApproved", 1, envelope)).isNotEmpty();
    }

    @Test
    void malformedCertificateDateIsRejected() throws IOException {
        ObjectNode envelope = (ObjectNode) read("CertificateVerified");
        ((ObjectNode) envelope.get("payload")).put("validTo", "tomorrow");

        assertThat(ContractSchemas.validate("supplier.CertificateVerified", 1, envelope)).isNotEmpty();
    }

    @Test
    void envelopeTypeDifferingFromRequestedTypeIsReported() throws IOException {
        ObjectNode envelope = (ObjectNode) read("SupplierApproved");
        envelope.put("type", "supplier.SupplierBanned");

        assertThat(ContractSchemas.validate("supplier.SupplierApproved", 1, envelope))
                .contains("type: expected supplier.SupplierApproved but was supplier.SupplierBanned");
    }

    @Test
    void envelopeVersionDifferingFromRequestedVersionIsReported() throws IOException {
        ObjectNode envelope = (ObjectNode) read("SupplierApproved");
        envelope.put("version", 2);

        assertThat(ContractSchemas.validate("supplier.SupplierApproved", 1, envelope))
                .contains("version: expected 1 but was 2");
    }

    @Test
    void unknownVersionThrows() throws IOException {
        JsonNode envelope = read("SupplierApproved");

        assertThatThrownBy(() -> ContractSchemas.validate("supplier.SupplierApproved", 2, envelope))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void unknownTypeThrows() throws IOException {
        JsonNode envelope = read("SupplierApproved");

        assertThatThrownBy(() -> ContractSchemas.validate("supplier.Nope", 1, envelope))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void numericQuantityIsRejected() throws IOException {
        ObjectNode envelope = (ObjectNode) read("LedgerEventRecorded");
        ((ObjectNode) envelope.get("payload").get("assets").get(0)).put("quantity", 100.5);

        assertThat(ContractSchemas.validate("provenance.LedgerEventRecorded", 1, envelope))
                .anyMatch(e -> e.contains("quantity"));
    }

    @Test
    void unknownAssetRoleIsRejected() throws IOException {
        ObjectNode envelope = (ObjectNode) read("LedgerEventRecorded");
        ((ObjectNode) envelope.get("payload").get("assets").get(0)).put("role", "OTHER");

        assertThat(ContractSchemas.validate("provenance.LedgerEventRecorded", 1, envelope)).isNotEmpty();
    }

    @Test
    void shortHashIsRejected() throws IOException {
        ObjectNode envelope = (ObjectNode) read("LedgerEventRecorded");
        ((ObjectNode) envelope.get("payload")).put("hash", "a".repeat(63));

        assertThat(ContractSchemas.validate("provenance.LedgerEventRecorded", 1, envelope)).isNotEmpty();
    }

    @Test
    void nullSiteIsRejectedUnlessCancelShipment() throws IOException {
        ObjectNode envelope = (ObjectNode) read("LedgerEventRecorded");
        ObjectNode payload = (ObjectNode) envelope.get("payload");
        payload.putNull("siteId");

        assertThat(ContractSchemas.validate("provenance.LedgerEventRecorded", 1, envelope)).isNotEmpty();

        payload.put("ledgerType", "CANCEL_SHIPMENT");
        assertThat(ContractSchemas.validate("provenance.LedgerEventRecorded", 1, envelope)).isEmpty();
    }

    @Test
    void unknownAuditOutcomeIsRejected() throws IOException {
        ObjectNode envelope = (ObjectNode) read("AuditClosed");
        ((ObjectNode) envelope.get("payload")).put("outcome", "MAYBE");

        assertThat(ContractSchemas.validate("compliance.AuditClosed", 1, envelope)).isNotEmpty();
    }

    @Test
    void negativeCriticalFindingsAreRejected() throws IOException {
        ObjectNode envelope = (ObjectNode) read("AuditClosed");
        ((ObjectNode) envelope.get("payload").get("findings")).put("critical", -1);

        assertThat(ContractSchemas.validate("compliance.AuditClosed", 1, envelope)).isNotEmpty();
    }

    @Test
    void ruleViolatedWithoutAffectsTrustIsRejected() throws IOException {
        ObjectNode envelope = (ObjectNode) read("RuleViolated");
        ((ObjectNode) envelope.get("payload")).remove("affectsTrust");

        assertThat(ContractSchemas.validate("compliance.RuleViolated", 1, envelope))
                .anyMatch(e -> e.contains("affectsTrust"));
    }

    @ParameterizedTest
    @ValueSource(strings = {"ban", "Supplier.ban", "supplier.", "supplier.ban now"})
    void malformedActionIsRejected(String action) throws IOException {
        ObjectNode envelope = (ObjectNode) read("ActionRecorded");
        ((ObjectNode) envelope.get("payload")).put("action", action);

        assertThat(ContractSchemas.validate("actions.ActionRecorded", 1, envelope)).isNotEmpty();
    }

    @Test
    void actorSupplierIdMayBeNullButNotMissing() throws IOException {
        ObjectNode envelope = (ObjectNode) read("ActionRecorded");
        ObjectNode payload = (ObjectNode) envelope.get("payload");
        payload.putNull("actorSupplierId");

        assertThat(ContractSchemas.validate("actions.ActionRecorded", 1, envelope)).isEmpty();

        payload.remove("actorSupplierId");
        assertThat(ContractSchemas.validate("actions.ActionRecorded", 1, envelope))
                .anyMatch(e -> e.contains("actorSupplierId"));
    }

    @Test
    void everyEventTypeConstantHasASchemaFile() {
        assertThat(eventTypes()).isNotEmpty().allSatisfy(type ->
                assertThat(getClass().getResource("/schemas/" + type + ".v1.json"))
                        .as("schema for %s", type).isNotNull());
    }

    private static List<String> eventTypes() {
        return Arrays.stream(EventTypes.class.getDeclaredFields())
                .filter(f -> Modifier.isStatic(f.getModifiers()) && f.getType() == String.class)
                .map(f -> {
                    try {
                        return (String) f.get(null);
                    } catch (IllegalAccessException e) {
                        throw new IllegalStateException(e);
                    }
                })
                .toList();
    }
}
