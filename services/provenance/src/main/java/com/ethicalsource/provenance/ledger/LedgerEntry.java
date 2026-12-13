package com.ethicalsource.provenance.ledger;

import java.util.List;
import java.util.UUID;

/** A hashed event plus the columns the ledger stores beside it. */
public record LedgerEntry(HashedEvent event, String hash, String requestHash, String actorUser, List<Edge> edges) {

    public record Edge(UUID parent, UUID child) {}
}
