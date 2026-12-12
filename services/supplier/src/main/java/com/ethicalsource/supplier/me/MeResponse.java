package com.ethicalsource.supplier.me;

import java.util.List;
import org.jspecify.annotations.Nullable;

public record MeResponse(String userId, List<String> roles, @Nullable String supplierId) {}
