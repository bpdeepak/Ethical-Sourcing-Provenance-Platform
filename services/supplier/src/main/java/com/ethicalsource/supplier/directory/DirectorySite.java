package com.ethicalsource.supplier.directory;

import java.math.BigDecimal;
import java.util.UUID;

public record DirectorySite(UUID id, String name, String kind, BigDecimal latitude, BigDecimal longitude) {
}
