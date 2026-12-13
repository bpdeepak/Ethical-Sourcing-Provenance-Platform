package com.ethicalsource.provenance.ledger;

import static org.assertj.core.api.Assertions.assertThat;

import com.ethicalsource.provenance.ledger.HashedEvent.AssetRef;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class LedgerHasherTest {

    // Canonical string and hash computed independently: printf '%s' '<canonical>' | sha256sum
    private static final String CANONICAL = "{\"actorSupplierId\":\"supplier-1\",\"assets\":[{\"id\":"
            + "\"44444444-4444-4444-4444-444444444444\",\"role\":\"SUBJECT\"}],\"id\":"
            + "\"11111111-1111-1111-1111-111111111111\",\"occurredAt\":\"2026-12-13T10:15:30.123456Z\","
            + "\"payload\":{\"material\":\"COTTON\",\"quantity\":\"10.500\",\"unit\":\"kg\"},\"prevHashes\":[],"
            + "\"requestId\":\"22222222-2222-2222-2222-222222222222\",\"siteId\":"
            + "\"33333333-3333-3333-3333-333333333333\",\"type\":\"CREATE\"}";
    private static final String HASH = "db2283488eaac7e07fda4b81d444593d2e5f9256477aebb2c0431119cfab0b14";

    private static final UUID A1 = UUID.fromString("44444444-4444-4444-4444-444444444444");
    private static final UUID A2 = UUID.fromString("55555555-5555-5555-5555-555555555555");

    private static HashedEvent create(String material) {
        return new HashedEvent(
                UUID.fromString("11111111-1111-1111-1111-111111111111"),
                UUID.fromString("22222222-2222-2222-2222-222222222222"),
                LedgerType.CREATE,
                "supplier-1",
                UUID.fromString("33333333-3333-3333-3333-333333333333"),
                Instant.parse("2026-12-13T10:15:30.123456789Z"),
                List.of(new AssetRef(A1, AssetRole.SUBJECT)),
                Map.of("material", material, "quantity", "10.500", "unit", "kg"),
                List.of());
    }

    private static HashedEvent transform(List<AssetRef> assets, List<String> prev) {
        return new HashedEvent(
                UUID.fromString("11111111-1111-1111-1111-111111111111"),
                UUID.fromString("22222222-2222-2222-2222-222222222222"),
                LedgerType.TRANSFORM,
                "supplier-1",
                null,
                Instant.parse("2026-12-13T10:15:30Z"),
                assets,
                Map.of(),
                prev);
    }

    @Test
    void pinnedVector() {
        HashedEvent e = create("COTTON");

        assertThat(CanonicalJson.bytes(LedgerHasher.hashedMap(e))).isEqualTo(CANONICAL.getBytes(StandardCharsets.UTF_8));
        assertThat(LedgerHasher.hash(e)).isEqualTo(HASH);
    }

    @Test
    void assetAndPrevHashOrderDoNotMatter() {
        var a = transform(List.of(new AssetRef(A1, AssetRole.INPUT), new AssetRef(A2, AssetRole.OUTPUT)), List.of("b", "a"));
        var b = transform(List.of(new AssetRef(A2, AssetRole.OUTPUT), new AssetRef(A1, AssetRole.INPUT)), List.of("a", "b"));

        assertThat(LedgerHasher.hash(a)).isEqualTo(LedgerHasher.hash(b));
    }

    @Test
    void nullSiteIsHashedAsJsonNull() {
        var e = transform(List.of(), List.of());

        assertThat(new String(CanonicalJson.bytes(LedgerHasher.hashedMap(e)), StandardCharsets.UTF_8))
                .contains("\"siteId\":null")
                .contains("\"occurredAt\":\"2026-12-13T10:15:30.000000Z\"");
    }

    @Test
    void payloadChangeChangesHash() {
        assertThat(LedgerHasher.hash(create("COTTOM"))).isNotEqualTo(HASH);
    }

    @Test
    void truncateDropsNanoseconds() {
        assertThat(LedgerHasher.truncate(Instant.parse("2026-12-13T10:15:30.123456789Z")))
                .isEqualTo(Instant.parse("2026-12-13T10:15:30.123456Z"));
    }
}
