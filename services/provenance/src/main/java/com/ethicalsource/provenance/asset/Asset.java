package com.ethicalsource.provenance.asset;

import com.ethicalsource.provenance.common.InvalidRequestException;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.Objects;
import java.util.UUID;
import org.springframework.data.annotation.Id;
import org.springframework.data.annotation.Version;

/** A batch of material held by one supplier; moves between suppliers through ship and receive. */
public class Asset {

    @Id
    private UUID id;
    @Version
    private Long version;
    private String material;
    private BigDecimal quantity;
    private MeasureUnit unit;
    private String holderSupplierId;
    private UUID siteId;
    private AssetStatus status;
    private String consignedTo;
    private String headHash;
    private Instant createdAt;

    @SuppressWarnings("unused") // Spring Data instantiation
    private Asset() {}

    public static Asset create(UUID id, String material, BigDecimal quantity, MeasureUnit unit, String holder,
            UUID siteId, Instant now) {
        Objects.requireNonNull(quantity, "quantity");
        if (quantity.signum() <= 0) {
            throw new InvalidRequestException("Quantity must be greater than zero");
        }
        if (quantity.stripTrailingZeros().scale() > 3) {
            throw new InvalidRequestException("Quantity allows at most 3 decimal places");
        }
        var a = new Asset();
        a.id = Objects.requireNonNull(id, "id");
        a.material = Material.normalise(material);
        a.quantity = quantity;
        a.unit = Objects.requireNonNull(unit, "unit");
        a.holderSupplierId = Objects.requireNonNull(holder, "holder");
        a.siteId = Objects.requireNonNull(siteId, "siteId");
        a.status = AssetStatus.ACTIVE;
        a.createdAt = Objects.requireNonNull(now, "now");
        return a;
    }

    public void ship(String actor, String to) {
        requireActive();
        requireHolder(actor);
        if (holderSupplierId.equals(to)) {
            throw new InvalidRequestException("Cannot ship an asset to its current holder");
        }
        status = AssetStatus.IN_TRANSIT;
        consignedTo = Objects.requireNonNull(to, "to");
    }

    public void receive(String actor, UUID siteId) {
        if (status != AssetStatus.IN_TRANSIT || !actor.equals(consignedTo)) {
            throw new AssetStateException("not-consignee", "Asset is not consigned to " + actor);
        }
        holderSupplierId = actor;
        this.siteId = Objects.requireNonNull(siteId, "siteId");
        consignedTo = null;
        status = AssetStatus.ACTIVE;
    }

    public void cancelShipment(String actor) {
        if (status != AssetStatus.IN_TRANSIT) {
            throw new AssetStateException("asset-not-active", "Asset is not in transit");
        }
        requireHolder(actor);
        consignedTo = null;
        status = AssetStatus.ACTIVE;
    }

    public void consume(String actor) {
        requireActive();
        requireHolder(actor);
        status = AssetStatus.CONSUMED;
    }

    public void advanceHead(String hash) {
        headHash = Objects.requireNonNull(hash, "hash");
    }

    private void requireActive() {
        if (status != AssetStatus.ACTIVE) {
            throw new AssetStateException("asset-not-active", "Asset is " + status);
        }
    }

    private void requireHolder(String actor) {
        if (!holderSupplierId.equals(actor)) {
            throw new AssetStateException("not-holder", actor + " does not hold this asset");
        }
    }

    public UUID getId() { return id; }
    public Long getVersion() { return version; }
    public String getMaterial() { return material; }
    public BigDecimal getQuantity() { return quantity; }
    public MeasureUnit getUnit() { return unit; }
    public String getHolderSupplierId() { return holderSupplierId; }
    public UUID getSiteId() { return siteId; }
    public AssetStatus getStatus() { return status; }
    public String getConsignedTo() { return consignedTo; }
    public String getHeadHash() { return headHash; }
    public Instant getCreatedAt() { return createdAt; }
}
