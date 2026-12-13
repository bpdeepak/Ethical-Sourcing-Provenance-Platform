package com.ethicalsource.provenance.asset;

import com.ethicalsource.provenance.ledger.LedgerType;
import java.util.List;
import java.util.UUID;

public record LedgerWriteResult(UUID eventId, LedgerType type, String hash, boolean replayed,
        List<AssetView> assets) {

    public LedgerWriteResult asReplay() {
        return new LedgerWriteResult(eventId, type, hash, true, assets);
    }
}
