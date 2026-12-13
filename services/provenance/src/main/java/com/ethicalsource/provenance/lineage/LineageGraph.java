package com.ethicalsource.provenance.lineage;

import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;

public record LineageGraph(UUID root, List<Node> nodes, List<Edge> edges) {

    /** Status is the stored code: lineage stays below asset in the module graph. */
    public record Node(UUID id, String material, BigDecimal quantity, String unit, String holderSupplierId,
            String status, int depth) {}

    public record Edge(UUID parent, UUID child, UUID eventId) {}
}
