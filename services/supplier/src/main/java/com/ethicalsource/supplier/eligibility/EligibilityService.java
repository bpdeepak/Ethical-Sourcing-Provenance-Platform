package com.ethicalsource.supplier.eligibility;

import static com.ethicalsource.platform.security.Role.OFFICER;
import static com.ethicalsource.platform.security.Role.SERVICE;

import com.ethicalsource.platform.security.CurrentUser;
import com.ethicalsource.platform.web.NotFoundException;
import com.ethicalsource.supplier.certificate.CertificateRepository;
import com.ethicalsource.supplier.certificate.CertificateStatus;
import com.ethicalsource.supplier.supplier.SupplierRepository;
import com.ethicalsource.supplier.supplier.SupplierStatus;
import java.time.Clock;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Locale;
import java.util.UUID;
import java.util.regex.Pattern;
import org.jspecify.annotations.Nullable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Answers whether a supplier may supply a material today. */
@Service
@Transactional(readOnly = true)
public class EligibilityService {

    private static final Pattern MATERIAL = Pattern.compile("^[A-Z][A-Z_]{1,31}$");

    private final SupplierRepository suppliers;
    private final CertificateRepository certificates;
    private final Clock clock;

    EligibilityService(SupplierRepository suppliers, CertificateRepository certificates, Clock clock) {
        this.suppliers = suppliers;
        this.certificates = certificates;
        this.clock = clock;
    }

    public Eligibility check(CurrentUser user, String supplierId, String rawMaterial,
            @Nullable UUID siteId) {
        user.requireAny(SERVICE, OFFICER);
        var material = normalise(rawMaterial);
        var supplier = suppliers.findById(supplierId)
                .orElseThrow(() -> new NotFoundException("Unknown supplier " + supplierId));
        var now = clock.instant();
        var today = LocalDate.ofInstant(now, clock.getZone());

        var valid = certificates.findBySupplierIdAndStatus(supplierId, CertificateStatus.VERIFIED).stream()
                .filter(c -> c.isValidOn(today) && c.getMaterials().contains(material))
                .map(c -> new Eligibility.CertificateRef(c.getId(), c.getStandard().name(), c.getValidTo()))
                .toList();

        var reasons = new ArrayList<String>();
        if (supplier.getStatus() == SupplierStatus.BANNED) {
            reasons.add("SUPPLIER_BANNED");
        } else if (supplier.getStatus() != SupplierStatus.APPROVED) {
            reasons.add("SUPPLIER_NOT_APPROVED");
        }
        if (valid.isEmpty()) {
            reasons.add("NO_VALID_CERTIFICATE_FOR_MATERIAL");
        }
        if (siteId != null && !supplier.ownsSite(siteId)) {
            reasons.add("SITE_NOT_OWNED");
        }
        return new Eligibility(supplierId, material, reasons.isEmpty(), supplier.getStatus().name(), reasons, valid,
                now);
    }

    private static String normalise(String raw) {
        if (raw == null || raw.isBlank()) {
            throw new InvalidMaterialException("Query parameter 'material' is required");
        }
        var material = raw.strip().toUpperCase(Locale.ROOT);
        if (!MATERIAL.matcher(material).matches()) {
            throw new InvalidMaterialException("Material must match " + MATERIAL.pattern());
        }
        return material;
    }
}
