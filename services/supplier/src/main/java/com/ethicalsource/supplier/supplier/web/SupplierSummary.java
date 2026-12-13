package com.ethicalsource.supplier.supplier.web;

import com.ethicalsource.supplier.supplier.SupplierStatus;

public record SupplierSummary(String id, String name, String country, SupplierStatus status, int trustScore) {}
