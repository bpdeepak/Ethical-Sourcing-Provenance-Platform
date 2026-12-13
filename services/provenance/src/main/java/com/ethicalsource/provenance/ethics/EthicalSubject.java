package com.ethicalsource.provenance.ethics;

import java.util.Set;
import java.util.UUID;
import org.jspecify.annotations.Nullable;

/** A write whose actor must be eligible for the materials it touches. */
public interface EthicalSubject {

    String actorSupplierId();

    Set<String> materials();

    @Nullable UUID siteId();

    /** A counterparty that must merely exist (a shipment's recipient); null when there is none. */
    default @Nullable String recipientSupplierId() {
        return null;
    }
}
