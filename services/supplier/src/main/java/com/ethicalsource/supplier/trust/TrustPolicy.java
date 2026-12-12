package com.ethicalsource.supplier.trust;

import com.ethicalsource.supplier.supplier.Supplier;
import com.ethicalsource.supplier.supplier.TrustCause;
import org.springframework.stereotype.Component;

/** Maps a cause to its score delta. */
@Component
public class TrustPolicy {

    public static final int BAN_THRESHOLD = Supplier.BAN_THRESHOLD;

    public int deltaFor(TrustCause cause) {
        return switch (cause) {
            case CERTIFICATE_EXPIRED -> -10;
            case AUDIT_CLOSED, RULE_VIOLATED ->
                    throw new UnsupportedOperationException("No trust delta defined for " + cause + " until phase 3");
        };
    }
}
