package com.ethicalsource.supplier.supplier;

import com.ethicalsource.platform.web.ConflictException;
import com.ethicalsource.platform.web.NotFoundException;
import com.ethicalsource.supplier.supplier.events.SupplierApproved;
import com.ethicalsource.supplier.supplier.events.SupplierBanned;
import com.ethicalsource.supplier.supplier.events.SupplierRegistered;
import com.ethicalsource.supplier.supplier.events.SupplierReinstated;
import com.ethicalsource.supplier.supplier.events.SupplierRejected;
import com.ethicalsource.supplier.supplier.events.TrustScoreChanged;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import org.springframework.data.annotation.Id;
import org.springframework.data.annotation.Transient;
import org.springframework.data.annotation.Version;
import org.springframework.data.domain.AfterDomainEventPublication;
import org.springframework.data.domain.DomainEvents;
import org.springframework.data.relational.core.mapping.MappedCollection;

/** Supplier aggregate root; state changes go through commands that record domain events. */
public class Supplier {

    static final int INITIAL_TRUST_SCORE = 70;
    /** Approved suppliers whose score drops below this are banned automatically. */
    public static final int BAN_THRESHOLD = 40;

    @Id
    private String id;
    @Version
    private Long version;
    private String name;
    private String country;
    private String contactEmail;
    private SupplierStatus status;
    private int trustScore;
    private String bannedReason;
    private Instant createdAt;
    private Instant updatedAt;

    @MappedCollection(idColumn = "supplier_id")
    private Set<Site> sites = new HashSet<>();

    @Transient
    private final List<Object> events = new ArrayList<>();

    @SuppressWarnings("unused") // Spring Data instantiation
    private Supplier() {}

    public static Supplier register(String id, String name, String country, String contactEmail) {
        Supplier s = new Supplier();
        Instant now = Instant.now();
        s.id = Objects.requireNonNull(id, "id");
        s.name = Objects.requireNonNull(name, "name");
        s.country = Objects.requireNonNull(country, "country");
        s.contactEmail = Objects.requireNonNull(contactEmail, "contactEmail");
        s.status = SupplierStatus.PENDING;
        s.trustScore = INITIAL_TRUST_SCORE;
        s.createdAt = now;
        s.updatedAt = now;
        s.events.add(new SupplierRegistered(UUID.randomUUID(), now, id, name, country));
        return s;
    }

    public void approve() {
        requireStatus(SupplierStatus.APPROVED, SupplierStatus.PENDING);
        status = SupplierStatus.APPROVED;
        Instant now = touch();
        events.add(new SupplierApproved(UUID.randomUUID(), now, id));
    }

    public void reject(String reason) {
        requireStatus(SupplierStatus.REJECTED, SupplierStatus.PENDING);
        status = SupplierStatus.REJECTED;
        Instant now = touch();
        events.add(new SupplierRejected(UUID.randomUUID(), now, id, reason));
    }

    public void ban(String reason, boolean automatic) {
        requireStatus(SupplierStatus.BANNED, SupplierStatus.APPROVED);
        status = SupplierStatus.BANNED;
        bannedReason = reason;
        Instant now = touch();
        events.add(new SupplierBanned(UUID.randomUUID(), now, id, reason, automatic));
    }

    public void reinstate(String reason) {
        requireStatus(SupplierStatus.APPROVED, SupplierStatus.BANNED);
        status = SupplierStatus.APPROVED;
        bannedReason = null;
        Instant now = touch();
        events.add(new SupplierReinstated(UUID.randomUUID(), now, id, reason));
    }

    public TrustAdjustment adjustTrust(int delta, String reason, TrustCause cause) {
        int previous = trustScore;
        int next = Math.max(0, Math.min(100, previous + delta));
        var adjustment = new TrustAdjustment(previous, next);
        if (!adjustment.changed()) {
            return adjustment;
        }
        trustScore = next;
        Instant now = touch();
        events.add(new TrustScoreChanged(UUID.randomUUID(), now, id, previous, next, reason, cause));
        if (next < BAN_THRESHOLD && status == SupplierStatus.APPROVED) {
            ban("Trust score fell below " + BAN_THRESHOLD, true);
        }
        return adjustment;
    }

    public void updateProfile(String name, String contactEmail) {
        this.name = Objects.requireNonNull(name, "name");
        this.contactEmail = Objects.requireNonNull(contactEmail, "contactEmail");
        touch();
    }

    public Site addSite(String name, SiteKind kind, BigDecimal latitude, BigDecimal longitude) {
        Site site = new Site(UUID.randomUUID(), name, kind, latitude, longitude);
        sites.add(site);
        touch();
        return site;
    }

    public void updateSite(UUID siteId, String name, SiteKind kind, BigDecimal latitude, BigDecimal longitude) {
        findSite(siteId).change(name, kind, latitude, longitude);
        touch();
    }

    public void removeSite(UUID siteId) {
        sites.remove(findSite(siteId));
        touch();
    }

    public boolean ownsSite(UUID siteId) {
        return sites.stream().anyMatch(s -> s.getId().equals(siteId));
    }

    private Site findSite(UUID siteId) {
        return sites.stream().filter(s -> s.getId().equals(siteId)).findFirst()
                .orElseThrow(() -> new NotFoundException("Unknown site " + siteId));
    }

    // Only a single legal source state per target, which keeps the transition table in one place.
    private void requireStatus(SupplierStatus target, SupplierStatus required) {
        if (status != required) {
            throw new ConflictException("illegal-state-transition",
                    "Cannot move supplier " + id + " from " + status + " to " + target);
        }
    }

    private Instant touch() {
        updatedAt = Instant.now();
        return updatedAt;
    }

    @DomainEvents
    public Collection<Object> domainEvents() {
        return List.copyOf(events);
    }

    @AfterDomainEventPublication
    public void clearDomainEvents() {
        events.clear();
    }

    public String getId() { return id; }
    public Long getVersion() { return version; }
    public String getName() { return name; }
    public String getCountry() { return country; }
    public String getContactEmail() { return contactEmail; }
    public SupplierStatus getStatus() { return status; }
    public int getTrustScore() { return trustScore; }
    public String getBannedReason() { return bannedReason; }
    public Instant getCreatedAt() { return createdAt; }
    public Instant getUpdatedAt() { return updatedAt; }
    public Set<Site> getSites() { return Set.copyOf(sites); }
}
