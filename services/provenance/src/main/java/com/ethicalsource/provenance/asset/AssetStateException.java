package com.ethicalsource.provenance.asset;

import com.ethicalsource.platform.web.ConflictException;

public class AssetStateException extends ConflictException {

    public AssetStateException(String errorType, String detail) {
        super(errorType, detail);
    }
}
