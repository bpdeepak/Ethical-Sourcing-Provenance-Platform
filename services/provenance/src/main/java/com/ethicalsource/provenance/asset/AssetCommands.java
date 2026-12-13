package com.ethicalsource.provenance.asset;

import com.ethicalsource.platform.security.CurrentUser;
import com.ethicalsource.platform.security.Role;
import com.ethicalsource.platform.web.ForbiddenException;
import com.ethicalsource.platform.web.NotFoundException;
import com.ethicalsource.provenance.asset.commands.CancelShipment;
import com.ethicalsource.provenance.asset.commands.CreateAsset;
import com.ethicalsource.provenance.asset.commands.ReceiveAsset;
import com.ethicalsource.provenance.asset.commands.ShipAsset;
import com.ethicalsource.provenance.asset.commands.TransformAssets;
import com.ethicalsource.provenance.asset.commands.TransformAssets.OutputSpec;
import com.ethicalsource.provenance.asset.web.CancelShipmentRequest;
import com.ethicalsource.provenance.asset.web.CreateAssetRequest;
import com.ethicalsource.provenance.asset.web.ReceiveRequest;
import com.ethicalsource.provenance.asset.web.ShipRequest;
import com.ethicalsource.provenance.asset.web.TransformRequest;
import com.ethicalsource.provenance.common.InvalidRequestException;
import com.ethicalsource.provenance.ledger.CanonicalJson;
import com.ethicalsource.provenance.ledger.LedgerType;
import java.math.BigDecimal;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.List;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;
import java.util.function.Function;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;

/** Entry point for writes: checks the caller, replays known requests, then delegates to the writer. */
@Service
public class AssetCommands {

    private static final int MAX_OUTPUT_MATERIALS = 5;

    private final AssetLedgerWriter writer;
    private final RequestReplay replay;
    private final AssetRepository assets;
    private final AssetVisibility visibility;

    AssetCommands(AssetLedgerWriter writer, RequestReplay replay, AssetRepository assets,
            AssetVisibility visibility) {
        this.writer = writer;
        this.replay = replay;
        this.assets = assets;
        this.visibility = visibility;
    }

    public LedgerWriteResult create(CurrentUser user, CreateAssetRequest r) {
        String actor = supplierOf(user);
        Asset.requireValidQuantity(r.quantity());
        var cmd = new CreateAsset(r.requestId(), actor, user.userId(), Material.normalise(r.material()),
                r.quantity(), MeasureUnit.of(r.unit()), r.siteId());
        String hash = requestHash(LedgerType.CREATE, cmd.requestId(), actor, Map.of("material", cmd.material(),
                "quantity", plain(cmd.quantity()), "unit", cmd.unit().code(), "siteId", cmd.siteId().toString()));
        return execute(actor, cmd.requestId(), hash, h -> writer.create(cmd, h));
    }

    public LedgerWriteResult ship(CurrentUser user, UUID assetId, ShipRequest r) {
        String actor = supplierOf(user);
        requireSeen(user, assetId);
        var cmd = new ShipAsset(r.requestId(), actor, user.userId(), assetId, materialOf(assetId), r.to(),
                r.siteId());
        String hash = requestHash(LedgerType.SHIP, cmd.requestId(), actor, Map.of("assetId", assetId.toString(),
                "material", cmd.material(), "to", cmd.to(), "siteId", cmd.siteId().toString()));
        return execute(actor, cmd.requestId(), hash, h -> writer.ship(cmd, h));
    }

    public LedgerWriteResult receive(CurrentUser user, UUID assetId, ReceiveRequest r) {
        String actor = supplierOf(user);
        requireSeen(user, assetId);
        var cmd = new ReceiveAsset(r.requestId(), actor, user.userId(), assetId, materialOf(assetId), r.siteId());
        String hash = requestHash(LedgerType.RECEIVE, cmd.requestId(), actor, Map.of("assetId", assetId.toString(),
                "material", cmd.material(), "siteId", cmd.siteId().toString()));
        return execute(actor, cmd.requestId(), hash, h -> writer.receive(cmd, h));
    }

    public LedgerWriteResult cancel(CurrentUser user, UUID assetId, CancelShipmentRequest r) {
        String actor = supplierOf(user);
        requireSeen(user, assetId);
        var cmd = new CancelShipment(r.requestId(), actor, user.userId(), assetId, r.reason());
        String hash = requestHash(LedgerType.CANCEL_SHIPMENT, cmd.requestId(), actor,
                Map.of("assetId", assetId.toString(), "reason", cmd.reason()));
        return execute(actor, cmd.requestId(), hash, h -> writer.cancel(cmd, h));
    }

    public LedgerWriteResult transform(CurrentUser user, TransformRequest r) {
        String actor = supplierOf(user);
        r.inputs().forEach(id -> requireSeen(user, id));
        if (r.inputs().stream().distinct().count() != r.inputs().size()) {
            throw new InvalidRequestException("Inputs must be distinct");
        }
        r.outputs().forEach(o -> Asset.requireValidQuantity(o.quantity()));
        List<OutputSpec> outputs = r.outputs().stream().map(o -> new OutputSpec(Material.normalise(o.material()),
                o.quantity(), MeasureUnit.of(o.unit()))).toList();
        var cmd = new TransformAssets(r.requestId(), actor, user.userId(), r.siteId(), r.inputs(), outputs);
        if (cmd.materials().size() > MAX_OUTPUT_MATERIALS) {
            throw new InvalidRequestException("At most " + MAX_OUTPUT_MATERIALS + " distinct output materials");
        }
        // Inputs are sorted so the same set in another order is the same request.
        List<String> sortedInputs = r.inputs().stream().sorted().map(UUID::toString).toList();
        List<Map<String, String>> hashedOutputs = outputs.stream().map(o -> Map.of("material", o.material(),
                "quantity", plain(o.quantity()), "unit", o.unit().code())).toList();
        String hash = requestHash(LedgerType.TRANSFORM, cmd.requestId(), actor, Map.of("siteId",
                cmd.siteId().toString(), "inputs", sortedInputs, "outputs", hashedOutputs));
        return execute(actor, cmd.requestId(), hash, h -> writer.transform(cmd, h));
    }

    private LedgerWriteResult execute(String actor, UUID requestId, String requestHash,
            Function<String, LedgerWriteResult> write) {
        var known = replay.find(actor, requestId, requestHash);
        if (known.isPresent()) {
            return known.get().asReplay();
        }
        try {
            return write.apply(requestHash);
        } catch (DuplicateKeyException e) {
            // A concurrent identical request won the unique key; its row is now visible.
            return replay.find(actor, requestId, requestHash).map(LedgerWriteResult::asReplay).orElseThrow(() -> e);
        }
    }

    // Same 404 as a missing asset, so a write cannot probe which asset ids exist.
    private void requireSeen(CurrentUser user, UUID assetId) {
        if (!visibility.canSee(user, assetId)) {
            throw new NotFoundException("Asset " + assetId + " not found");
        }
    }

    private String materialOf(UUID assetId) {
        return assets.findById(assetId).map(Asset::getMaterial)
                .orElseThrow(() -> new NotFoundException("Asset " + assetId + " not found"));
    }

    private static String supplierOf(CurrentUser user) {
        user.requireAny(Role.SUPPLIER);
        if (user.supplierId() == null) {
            throw new ForbiddenException("Token carries no supplier_id");
        }
        return user.supplierId();
    }

    private static String plain(BigDecimal quantity) {
        return quantity.stripTrailingZeros().toPlainString();
    }

    private static String requestHash(LedgerType type, UUID requestId, String actor, Map<String, ?> fields) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("type", type.name());
        m.put("requestId", requestId.toString());
        m.put("actorSupplierId", actor);
        m.putAll(fields);
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(CanonicalJson.bytes(m)));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 is required by the JDK", e);
        }
    }
}
