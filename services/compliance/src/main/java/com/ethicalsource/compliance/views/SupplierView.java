package com.ethicalsource.compliance.views;

import java.time.Instant;

public record SupplierView(String supplierId, String name, String status, int trustScore, Instant lastEventAt) {}
