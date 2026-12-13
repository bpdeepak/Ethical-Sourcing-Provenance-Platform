package com.ethicalsource.provenance.lineage;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.springframework.lang.Nullable;

public record LineageGraph(UUID root, List<Node> nodes, List<Edge> edges) {

    /** Status and originType are stored codes: lineage stays below asset and ledger in the module graph. */
    public record Node(UUID id, String material, BigDecimal quantity, String unit, @Nullable String holderSupplierId,
            String status, int depth, String originType, @Nullable UUID originSiteId, Instant originAt,
            String originActorSupplierId) {}

    public record Edge(UUID parent, UUID child, UUID eventId, @Nullable UUID siteId, Instant recordedAt) {}
}
