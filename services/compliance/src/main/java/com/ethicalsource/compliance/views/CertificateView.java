package com.ethicalsource.compliance.views;

import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

public record CertificateView(UUID certificateId, String supplierId, String standard, List<String> materials,
        LocalDate validTo, String status) {}
