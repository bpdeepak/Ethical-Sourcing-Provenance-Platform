package com.ethicalsource.supplier.supplier;

import java.math.BigDecimal;
import java.util.Objects;
import java.util.UUID;
import org.springframework.data.annotation.Id;

/** A physical location of a supplier; only changed through the Supplier aggregate. */
public class Site {

    @Id
    private UUID id;
    private String name;
    private SiteKind kind;
    private BigDecimal latitude;
    private BigDecimal longitude;

    @SuppressWarnings("unused") // Spring Data instantiation
    private Site() {}

    Site(UUID id, String name, SiteKind kind, BigDecimal latitude, BigDecimal longitude) {
        this.id = id;
        change(name, kind, latitude, longitude);
    }

    void change(String name, SiteKind kind, BigDecimal latitude, BigDecimal longitude) {
        this.name = Objects.requireNonNull(name, "name");
        this.kind = Objects.requireNonNull(kind, "kind");
        this.latitude = inRange(latitude, 90, "latitude");
        this.longitude = inRange(longitude, 180, "longitude");
    }

    private static BigDecimal inRange(BigDecimal value, int limit, String field) {
        Objects.requireNonNull(value, field);
        if (value.abs().compareTo(BigDecimal.valueOf(limit)) > 0) {
            throw new IllegalArgumentException(field + " must be between -" + limit + " and " + limit);
        }
        return value;
    }

    public UUID getId() { return id; }
    public String getName() { return name; }
    public SiteKind getKind() { return kind; }
    public BigDecimal getLatitude() { return latitude; }
    public BigDecimal getLongitude() { return longitude; }

    @Override
    public boolean equals(Object o) {
        return o instanceof Site other && id.equals(other.id);
    }

    @Override
    public int hashCode() {
        return id.hashCode();
    }
}
