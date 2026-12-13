package com.ethicalsource.provenance.asset;

import com.ethicalsource.platform.web.NotFoundException;
import com.ethicalsource.provenance.asset.commands.CancelShipment;
import com.ethicalsource.provenance.asset.commands.CreateAsset;
import com.ethicalsource.provenance.asset.commands.ReceiveAsset;
import com.ethicalsource.provenance.asset.commands.ShipAsset;
import com.ethicalsource.provenance.asset.commands.TransformAssets;
import com.ethicalsource.provenance.ethics.EthicalCheck;
import com.ethicalsource.provenance.ledger.AssetRole;
import com.ethicalsource.provenance.ledger.HashedEvent;
import com.ethicalsource.provenance.ledger.HashedEvent.AssetRef;
import com.ethicalsource.provenance.ledger.LedgerAppender;
import com.ethicalsource.provenance.ledger.LedgerEntry;
import com.ethicalsource.provenance.ledger.LedgerEntry.Edge;
import com.ethicalsource.provenance.ledger.LedgerHasher;
import com.ethicalsource.provenance.ledger.LedgerType;
import com.ethicalsource.provenance.ledger.events.LedgerEventRecorded;
import com.ethicalsource.provenance.ledger.events.LedgerEventRecorded.EventAsset;
import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.jspecify.annotations.Nullable;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Applies an asset transition and appends its ledger event in one transaction. */
@Service
public class AssetLedgerWriter {

    private final AssetRepository assets;
    private final LedgerAppender appender;
    private final RequestReplay replay;
    private final ApplicationEventPublisher events;
    private final Clock clock;

    AssetLedgerWriter(AssetRepository assets, LedgerAppender appender, RequestReplay replay,
            ApplicationEventPublisher events, Clock clock) {
        this.assets = assets;
        this.appender = appender;
        this.replay = replay;
        this.events = events;
        this.clock = clock;
    }

    @EthicalCheck
    @Transactional
    public LedgerWriteResult create(CreateAsset c, String requestHash) {
        Asset asset = Asset.create(UUID.randomUUID(), c.material(), c.quantity(), c.unit(), c.actorSupplierId(),
                c.siteId(), clock.instant());
        return record(LedgerType.CREATE, c.requestId(), c.actorSupplierId(), c.actorUser(), c.siteId(), requestHash,
                List.of(asset), Map.of("material", asset.getMaterial(), "quantity", plain(asset),
                        "unit", asset.getUnit().code()));
    }

    @EthicalCheck
    @Transactional
    public LedgerWriteResult ship(ShipAsset c, String requestHash) {
        List<Asset> locked = lock(List.of(c.assetId()));
        Optional<LedgerWriteResult> done = replay.find(c.actorSupplierId(), c.requestId(), requestHash);
        if (done.isPresent()) {
            return done.get();
        }
        locked.getFirst().ship(c.actorSupplierId(), c.to());
        return record(LedgerType.SHIP, c.requestId(), c.actorSupplierId(), c.actorUser(), c.siteId(), requestHash,
                locked, Map.of("to", c.to()));
    }

    @EthicalCheck
    @Transactional
    public LedgerWriteResult receive(ReceiveAsset c, String requestHash) {
        List<Asset> locked = lock(List.of(c.assetId()));
        Optional<LedgerWriteResult> done = replay.find(c.actorSupplierId(), c.requestId(), requestHash);
        if (done.isPresent()) {
            return done.get();
        }
        locked.getFirst().receive(c.actorSupplierId(), c.siteId());
        return record(LedgerType.RECEIVE, c.requestId(), c.actorSupplierId(), c.actorUser(), c.siteId(),
                requestHash, locked, Map.of());
    }

    @Transactional
    public LedgerWriteResult cancel(CancelShipment c, String requestHash) {
        List<Asset> locked = lock(List.of(c.assetId()));
        Optional<LedgerWriteResult> done = replay.find(c.actorSupplierId(), c.requestId(), requestHash);
        if (done.isPresent()) {
            return done.get();
        }
        locked.getFirst().cancelShipment(c.actorSupplierId());
        return record(LedgerType.CANCEL_SHIPMENT, c.requestId(), c.actorSupplierId(), c.actorUser(), null,
                requestHash, locked, Map.of("reason", c.reason()));
    }

    @EthicalCheck
    @Transactional
    public LedgerWriteResult transform(TransformAssets c, String requestHash) {
        List<Asset> inputs = lock(c.inputs());
        Optional<LedgerWriteResult> done = replay.find(c.actorSupplierId(), c.requestId(), requestHash);
        if (done.isPresent()) {
            return done.get();
        }
        inputs.forEach(a -> a.consume(c.actorSupplierId()));
        var now = clock.instant();
        List<Asset> outputs = c.outputs().stream().map(o -> Asset.create(UUID.randomUUID(), o.material(),
                o.quantity(), o.unit(), c.actorSupplierId(), c.siteId(), now)).toList();

        List<Map<String, Object>> outputPayload = outputs.stream().map(a -> {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("assetId", a.getId().toString());
            m.put("material", a.getMaterial());
            m.put("quantity", plain(a));
            m.put("unit", a.getUnit().code());
            return m;
        }).toList();
        List<Touched> touched = new ArrayList<>();
        inputs.forEach(a -> touched.add(new Touched(a, AssetRole.INPUT)));
        outputs.forEach(a -> touched.add(new Touched(a, AssetRole.OUTPUT)));
        List<Edge> edges = inputs.stream()
                .flatMap(i -> outputs.stream().map(o -> new Edge(i.getId(), o.getId()))).toList();
        return record(LedgerType.TRANSFORM, c.requestId(), c.actorSupplierId(), c.actorUser(), c.siteId(),
                requestHash, now, touched, Map.of("outputs", outputPayload), edges, null);
    }

    /** Locks in ascending id order so writers touching overlapping asset sets cannot deadlock. */
    private List<Asset> lock(Collection<UUID> ids) {
        return ids.stream().sorted()
                .map(id -> assets.lockById(id).orElseThrow(() -> new NotFoundException("Asset " + id + " not found")))
                .toList();
    }

    private record Touched(Asset asset, AssetRole role) {}

    private LedgerWriteResult record(LedgerType type, UUID requestId, String actor, String user,
            @Nullable UUID siteId, String requestHash, List<Asset> touched, Map<String, Object> payload) {
        return record(type, requestId, actor, user, siteId, requestHash, clock.instant(),
                touched.stream().map(a -> new Touched(a, AssetRole.SUBJECT)).toList(), payload, List.of(),
                touched.getFirst().getConsignedTo());
    }

    private LedgerWriteResult record(LedgerType type, UUID requestId, String actor, String user,
            @Nullable UUID siteId, String requestHash, Instant at, List<Touched> touched,
            Map<String, Object> payload, List<Edge> edges, @Nullable String consignedTo) {
        UUID eventId = UUID.randomUUID();
        List<Asset> assetList = touched.stream().map(Touched::asset).toList();
        // Sorted: the appender stores them as given and verify compares in this order.
        List<String> prevHashes = assetList.stream().map(Asset::getHeadHash).filter(h -> h != null).sorted().toList();
        var event = new HashedEvent(eventId, requestId, type, actor, siteId, LedgerHasher.truncate(at),
                touched.stream().map(t -> new AssetRef(t.asset().getId(), t.role())).toList(), payload, prevHashes);
        String hash = LedgerHasher.hash(event);
        assetList.forEach(a -> a.advanceHead(hash));
        assets.saveAll(assetList);
        appender.append(new LedgerEntry(event, hash, requestHash, user, edges));

        List<AssetView> views = touched.stream().map(t -> AssetView.of(t.asset(), t.role())).toList();
        events.publishEvent(new LedgerEventRecorded(eventId, event.occurredAt(), type, actor, siteId,
                touched.stream().map(t -> new EventAsset(t.asset().getId(), t.role(), t.asset().getMaterial(),
                        t.asset().getQuantity(), t.asset().getUnit().code())).toList(),
                consignedTo, hash, prevHashes));
        return new LedgerWriteResult(eventId, type, hash, false, views);
    }

    private static String plain(Asset a) {
        return a.getQuantity().toPlainString();
    }
}
