package com.ethicalsource.provenance.asset;

import com.ethicalsource.provenance.common.InvalidRequestException;
import java.util.Locale;
import java.util.regex.Pattern;

public final class Material {

    private static final Pattern CODE = Pattern.compile("^[A-Z][A-Z_]{1,31}$");

    private Material() {}

    public static String normalise(String raw) {
        String code = raw == null ? "" : raw.strip().toUpperCase(Locale.ROOT);
        if (!CODE.matcher(code).matches()) {
            throw new InvalidRequestException("Invalid material code: " + raw);
        }
        return code;
    }
}
