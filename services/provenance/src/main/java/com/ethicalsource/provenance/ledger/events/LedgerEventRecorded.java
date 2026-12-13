package com.ethicalsource.provenance.ledger.events;

import com.ethicalsource.provenance.ledger.AssetRole;
import com.ethicalsource.provenance.ledger.LedgerType;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.jspecify.annotations.Nullable;
import org.springframework.modulith.events.Externalized;

/** Published in the writer's transaction after an event is appended to the ledger. */
@Externalized("provenance.events.v1::#{actorSupplierId()}")
public record LedgerEventRecorded(
        UUID eventId,
        Instant occurredAt,
        LedgerType type,
        String actorSupplierId,
        @Nullable UUID siteId,
        List<EventAsset> assets,
        @Nullable String consignedTo,
        String hash,
        List<String> prevHashes) {

    // Own record, not asset.AssetView: ledger must not depend on asset (the contract has no status either).
    public record EventAsset(UUID id, AssetRole role, String material, BigDecimal quantity, String unit) {}
}
