package com.ethicalsource.supplier.certificate;

import static com.ethicalsource.platform.security.Role.AUDITOR;
import static com.ethicalsource.platform.security.Role.OFFICER;

import com.ethicalsource.platform.auditing.Audited;
import com.ethicalsource.platform.security.CurrentUser;
import com.ethicalsource.platform.web.ConflictException;
import com.ethicalsource.platform.web.NotFoundException;
import com.ethicalsource.supplier.supplier.SupplierRepository;
import com.ethicalsource.supplier.supplier.SupplierStatus;
import java.time.Clock;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.data.relational.core.conversion.DbActionExecutionException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Certificate use cases; each checks the caller's access before touching the database. */
@Service
@Transactional
public class CertificateService {

    // Statuses that reserve a (standard, number); mirrors the partial unique index in V3
    private static final List<CertificateStatus> LIVE =
            List.of(CertificateStatus.PENDING_VERIFICATION, CertificateStatus.VERIFIED);

    private final CertificateRepository certificates;
    private final SupplierRepository suppliers;
    private final Clock clock;

    CertificateService(CertificateRepository certificates, SupplierRepository suppliers, Clock clock) {
        this.certificates = certificates;
        this.suppliers = suppliers;
        this.clock = clock;
    }

    @Audited(action = "certificate.submit", subjectType = "CERTIFICATE", subjectId = "#result.id")
    public Certificate submit(CurrentUser user, String supplierId, CertificateStandard standard,
            String certificateNumber, String issuer, List<String> materials, LocalDate validFrom,
            LocalDate validTo) {
        user.requireSupplierOrAny(supplierId, OFFICER);
        var supplier = suppliers.findById(supplierId)
                .orElseThrow(() -> new NotFoundException("Unknown supplier " + supplierId));
        if (supplier.getStatus() == SupplierStatus.REJECTED) {
            throw new ConflictException("illegal-state-transition",
                    "Supplier " + supplierId + " is rejected and cannot submit certificates");
        }
        var number = certificateNumber.strip();
        if (certificates.existsByStandardAndCertificateNumberAndStatusIn(standard, number, LIVE)) {
            throw duplicate(standard, number);
        }
        var certificate = Certificate.submit(supplierId, standard, number, issuer, materials, validFrom, validTo,
                user.userId());
        try {
            return certificates.save(certificate);
        } catch (DuplicateKeyException | DbActionExecutionException e) {
            // Lost the race with a concurrent submit of the same number
            if (isUniqueViolation(e)) {
                throw duplicate(standard, number);
            }
            throw e;
        }
    }

    @Transactional(readOnly = true)
    public List<Certificate> list(CurrentUser user, String supplierId) {
        user.requireSupplierOrAny(supplierId, OFFICER, AUDITOR);
        if (!suppliers.existsById(supplierId)) {
            throw new NotFoundException("Unknown supplier " + supplierId);
        }
        return certificates.findBySupplierIdOrderByCreatedAt(supplierId);
    }

    @Audited(action = "certificate.verify", subjectType = "CERTIFICATE", subjectId = "#certificateId")
    public Certificate verify(CurrentUser user, String supplierId, UUID certificateId) {
        user.requireAny(OFFICER);
        var certificate = load(supplierId, certificateId);
        certificate.verify(user.userId(), LocalDate.now(clock));
        return certificates.save(certificate);
    }

    @Audited(action = "certificate.reject", subjectType = "CERTIFICATE", subjectId = "#certificateId")
    public Certificate reject(CurrentUser user, String supplierId, UUID certificateId, String reason) {
        user.requireAny(OFFICER);
        var certificate = load(supplierId, certificateId);
        certificate.reject(reason);
        return certificates.save(certificate);
    }

    private Certificate load(String supplierId, UUID certificateId) {
        return certificates.findById(certificateId)
                .filter(c -> c.getSupplierId().equals(supplierId))
                .orElseThrow(() -> new NotFoundException("Unknown certificate " + certificateId));
    }

    private static boolean isUniqueViolation(Exception e) {
        for (Throwable t = e; t != null; t = t.getCause()) {
            if (t instanceof DuplicateKeyException) {
                return true;
            }
        }
        return false;
    }

    private static ConflictException duplicate(CertificateStandard standard, String number) {
        return new ConflictException("duplicate",
                "Certificate " + number + " already exists for standard " + standard);
    }
}
