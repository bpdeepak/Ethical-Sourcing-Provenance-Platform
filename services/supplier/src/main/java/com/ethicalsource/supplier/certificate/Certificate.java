package com.ethicalsource.supplier.certificate;

import com.ethicalsource.platform.web.ConflictException;
import com.ethicalsource.supplier.certificate.events.CertificateExpired;
import com.ethicalsource.supplier.certificate.events.CertificateVerified;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.UUID;
import org.springframework.data.annotation.Id;
import org.springframework.data.annotation.Transient;
import org.springframework.data.annotation.Version;
import org.springframework.data.domain.AfterDomainEventPublication;
import org.springframework.data.domain.DomainEvents;

/** A supplier's compliance certificate; state changes go through commands that record domain events. */
public class Certificate {

    @Id
    private UUID id;
    @Version
    private Long version;
    private String supplierId;
    private CertificateStandard standard;
    private String certificateNumber;
    private String issuer;
    private String[] materials;
    private LocalDate validFrom;
    private LocalDate validTo;
    private CertificateStatus status;
    private String rejectionReason;
    private String submittedBy;
    private String verifiedBy;
    private Instant createdAt;

    @Transient
    private final List<Object> events = new ArrayList<>();

    @SuppressWarnings("unused") // Spring Data instantiation
    private Certificate() {}

    public static Certificate submit(String supplierId, CertificateStandard standard, String certificateNumber,
            String issuer, Collection<String> materials, LocalDate validFrom, LocalDate validTo,
            String submittedBy) {
        if (!validTo.isAfter(validFrom)) {
            throw new IllegalArgumentException("validTo must be after validFrom");
        }
        var c = new Certificate();
        c.id = UUID.randomUUID();
        c.supplierId = Objects.requireNonNull(supplierId, "supplierId");
        c.standard = Objects.requireNonNull(standard, "standard");
        c.certificateNumber = Objects.requireNonNull(certificateNumber, "certificateNumber");
        c.issuer = Objects.requireNonNull(issuer, "issuer");
        c.materials = normalise(materials);
        c.validFrom = validFrom;
        c.validTo = validTo;
        c.status = CertificateStatus.PENDING_VERIFICATION;
        c.submittedBy = Objects.requireNonNull(submittedBy, "submittedBy");
        c.createdAt = Instant.now();
        return c;
    }

    private static String[] normalise(Collection<String> materials) {
        var codes = new LinkedHashSet<String>();
        materials.forEach(m -> codes.add(m.strip().toUpperCase(Locale.ROOT)));
        return codes.toArray(String[]::new);
    }

    /** Verified and inside the validity window, both ends inclusive. */
    public boolean isValidOn(LocalDate day) {
        return status == CertificateStatus.VERIFIED && !day.isBefore(validFrom) && !day.isAfter(validTo);
    }

    public void verify(String officerId, LocalDate today) {
        requireStatus(CertificateStatus.VERIFIED, CertificateStatus.PENDING_VERIFICATION);
        if (validTo.isBefore(today)) {
            throw new ConflictException("certificate-expired",
                    "Certificate " + id + " expired on " + validTo + " and cannot be verified");
        }
        status = CertificateStatus.VERIFIED;
        verifiedBy = Objects.requireNonNull(officerId, "officerId");
        events.add(new CertificateVerified(UUID.randomUUID(), Instant.now(), id, supplierId, standard.name(),
                List.of(materials), validFrom, validTo));
    }

    public void reject(String reason) {
        requireStatus(CertificateStatus.REJECTED, CertificateStatus.PENDING_VERIFICATION);
        status = CertificateStatus.REJECTED;
        rejectionReason = Objects.requireNonNull(reason, "reason");
    }

    public void expire() {
        requireStatus(CertificateStatus.EXPIRED, CertificateStatus.VERIFIED);
        status = CertificateStatus.EXPIRED;
        events.add(new CertificateExpired(UUID.randomUUID(), Instant.now(), id, supplierId, standard.name(),
                validTo));
    }

    // One legal source state per target keeps the transition table in one place.
    private void requireStatus(CertificateStatus target, CertificateStatus required) {
        if (status != required) {
            throw new ConflictException("illegal-state-transition",
                    "Cannot move certificate " + id + " from " + status + " to " + target);
        }
    }

    @DomainEvents
    public Collection<Object> domainEvents() {
        return List.copyOf(events);
    }

    @AfterDomainEventPublication
    public void clearDomainEvents() {
        events.clear();
    }

    public UUID getId() { return id; }
    public Long getVersion() { return version; }
    public String getSupplierId() { return supplierId; }
    public CertificateStandard getStandard() { return standard; }
    public String getCertificateNumber() { return certificateNumber; }
    public String getIssuer() { return issuer; }
    public List<String> getMaterials() { return List.of(materials); }
    public LocalDate getValidFrom() { return validFrom; }
    public LocalDate getValidTo() { return validTo; }
    public CertificateStatus getStatus() { return status; }
    public String getRejectionReason() { return rejectionReason; }
    public String getSubmittedBy() { return submittedBy; }
    public String getVerifiedBy() { return verifiedBy; }
    public Instant getCreatedAt() { return createdAt; }
}
