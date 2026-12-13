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
        // Sorted: the appender stores them as given and verify compares in this order.
        List<String> prevHashes = inputs.stream().map(Asset::getHeadHash).filter(h -> h != null).sorted().toList();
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
        List<AssetRef> refs = new ArrayList<>();
        inputs.forEach(a -> refs.add(new AssetRef(a.getId(), AssetRole.INPUT)));
        outputs.forEach(a -> refs.add(new AssetRef(a.getId(), AssetRole.OUTPUT)));

        UUID eventId = UUID.randomUUID();
        var event = new HashedEvent(eventId, c.requestId(), LedgerType.TRANSFORM, c.actorSupplierId(), c.siteId(),
                LedgerHasher.truncate(now), refs, Map.of("outputs", outputPayload), prevHashes);
        String hash = LedgerHasher.hash(event);
        inputs.forEach(a -> a.advanceHead(hash));
        outputs.forEach(a -> a.advanceHead(hash));
        assets.saveAll(inputs);
        assets.saveAll(outputs);
        List<Edge> edges = inputs.stream()
                .flatMap(i -> outputs.stream().map(o -> new Edge(i.getId(), o.getId()))).toList();
        appender.append(new LedgerEntry(event, hash, requestHash, c.actorUser(), edges));

        List<AssetView> views = new ArrayList<>();
        inputs.forEach(a -> views.add(AssetView.of(a, AssetRole.INPUT)));
        outputs.forEach(a -> views.add(AssetView.of(a, AssetRole.OUTPUT)));
        List<EventAsset> eventAssets = new ArrayList<>();
        inputs.forEach(a -> eventAssets.add(eventAsset(a, AssetRole.INPUT)));
        outputs.forEach(a -> eventAssets.add(eventAsset(a, AssetRole.OUTPUT)));
        events.publishEvent(new LedgerEventRecorded(eventId, event.occurredAt(), LedgerType.TRANSFORM,
                c.actorSupplierId(), c.siteId(), eventAssets, null, hash, prevHashes));
        return new LedgerWriteResult(eventId, LedgerType.TRANSFORM, hash, false, views);
    }

    private static EventAsset eventAsset(Asset a, AssetRole role) {
        return new EventAsset(a.getId(), role, a.getMaterial(), a.getQuantity(), a.getUnit().code());
    }

    /** Locks in ascending id order so writers touching overlapping asset sets cannot deadlock. */
    private List<Asset> lock(Collection<UUID> ids) {
        return ids.stream().sorted()
                .map(id -> assets.lockById(id).orElseThrow(() -> new NotFoundException("Asset " + id + " not found")))
                .toList();
    }

    private LedgerWriteResult record(LedgerType type, UUID requestId, String actor, String user,
            @Nullable UUID siteId, String requestHash, List<Asset> touched, Map<String, Object> payload) {
        UUID eventId = UUID.randomUUID();
        // Sorted: the appender stores them as given and verify compares in this order.
        List<String> prevHashes = touched.stream().map(Asset::getHeadHash).filter(h -> h != null).sorted().toList();
        var event = new HashedEvent(eventId, requestId, type, actor, siteId, LedgerHasher.truncate(clock.instant()),
                touched.stream().map(a -> new AssetRef(a.getId(), AssetRole.SUBJECT)).toList(), payload, prevHashes);
        String hash = LedgerHasher.hash(event);
        touched.forEach(a -> a.advanceHead(hash));
        assets.saveAll(touched);
        appender.append(new LedgerEntry(event, hash, requestHash, user, List.of()));

        List<AssetView> views = touched.stream().map(a -> AssetView.of(a, AssetRole.SUBJECT)).toList();
        events.publishEvent(new LedgerEventRecorded(eventId, event.occurredAt(), type, actor, siteId,
                touched.stream().map(a -> new EventAsset(a.getId(), AssetRole.SUBJECT, a.getMaterial(),
                        a.getQuantity(), a.getUnit().code())).toList(),
                touched.getFirst().getConsignedTo(), hash, prevHashes));
        return new LedgerWriteResult(eventId, type, hash, false, views);
    }

    private static String plain(Asset a) {
        return a.getQuantity().toPlainString();
    }
}
