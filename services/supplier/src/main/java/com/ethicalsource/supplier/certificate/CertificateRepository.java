package com.ethicalsource.supplier.certificate;

import java.time.LocalDate;
import java.util.List;
import java.util.UUID;
import org.springframework.data.repository.ListCrudRepository;

interface CertificateRepository extends ListCrudRepository<Certificate, UUID> {

    List<Certificate> findBySupplierIdOrderByCreatedAt(String supplierId);

    boolean existsByStandardAndCertificateNumber(CertificateStandard standard, String certificateNumber);

    List<Certificate> findByStatusAndValidToBefore(CertificateStatus status, LocalDate day);
}
