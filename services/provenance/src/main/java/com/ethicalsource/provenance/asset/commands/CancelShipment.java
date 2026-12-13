package com.ethicalsource.provenance.asset.commands;

import java.util.UUID;

/** Undoing a move is never eligibility-checked, so this is not an EthicalSubject. */
public record CancelShipment(UUID requestId, String actorSupplierId, String actorUser, UUID assetId,
        String reason) {}
