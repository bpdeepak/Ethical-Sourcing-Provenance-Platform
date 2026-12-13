package com.ethicalsource.provenance.ledger;

import com.ethicalsource.provenance.ledger.HashedEvent.AssetRef;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Instant;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.time.temporal.ChronoUnit;
import java.util.Comparator;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** SHA-256 over the canonical JSON of a ledger event; the verify endpoint recomputes the same value. */
public final class LedgerHasher {

    private static final DateTimeFormatter TIMESTAMP =
            DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm:ss.SSSSSS'Z'").withZone(ZoneOffset.UTC);

    private static final Comparator<AssetRef> ASSET_ORDER =
            Comparator.comparing((AssetRef a) -> a.id().toString()).thenComparing(a -> a.role().name());

    private LedgerHasher() {}

    public static String hash(HashedEvent e) {
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256").digest(CanonicalJson.bytes(hashedMap(e)));
            return HexFormat.of().formatHex(digest);
        } catch (NoSuchAlgorithmException ex) {
            throw new IllegalStateException("SHA-256 is required by the JDK", ex);
        }
    }

    public static Instant truncate(Instant instant) {
        return instant.truncatedTo(ChronoUnit.MICROS);
    }

    static Map<String, Object> hashedMap(HashedEvent e) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("id", e.id().toString());
        m.put("requestId", e.requestId().toString());
        m.put("type", e.type().name());
        m.put("actorSupplierId", e.actorSupplierId());
        m.put("siteId", e.siteId() == null ? null : e.siteId().toString());
        m.put("occurredAt", TIMESTAMP.format(e.occurredAt()));
        m.put("assets", assets(e.assets()));
        m.put("payload", e.payload());
        m.put("prevHashes", e.prevHashes().stream().sorted().toList());
        return m;
    }

    private static List<Object> assets(List<AssetRef> assets) {
        return assets.stream()
                .sorted(ASSET_ORDER)
                .<Object>map(a -> Map.of("id", a.id().toString(), "role", a.role().name()))
                .toList();
    }
}
