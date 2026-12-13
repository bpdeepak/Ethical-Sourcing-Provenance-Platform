package com.ethicalsource.provenance.ledger;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.jspecify.annotations.Nullable;

/** The fields of a ledger event that are covered by its hash. */
public record HashedEvent(
        UUID id,
        UUID requestId,
        LedgerType type,
        String actorSupplierId,
        @Nullable UUID siteId,
        Instant occurredAt,
        List<AssetRef> assets,
        Map<String, Object> payload,
        List<String> prevHashes) {

    public record AssetRef(UUID id, AssetRole role) {}
}
