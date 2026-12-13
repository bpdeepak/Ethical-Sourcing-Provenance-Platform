package com.ethicalsource.provenance.asset;

import com.ethicalsource.provenance.common.InvalidRequestException;
import java.util.Arrays;

public enum MeasureUnit {
    KG("kg"),
    G("g"),
    T("t"),
    M("m"),
    M2("m2"),
    L("l"),
    PCS("pcs");

    private final String code;

    MeasureUnit(String code) {
        this.code = code;
    }

    public String code() {
        return code;
    }

    public static MeasureUnit of(String code) {
        return Arrays.stream(values()).filter(u -> u.code.equals(code)).findFirst()
                .orElseThrow(() -> new InvalidRequestException("Unknown unit: " + code));
    }
}
