package com.ethicalsource.supplier.trust;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.ethicalsource.supplier.supplier.TrustCause;
import org.junit.jupiter.api.Test;

class TrustPolicyTest {

    private final TrustPolicy policy = new TrustPolicy();

    @Test
    void certificateExpiryCostsTenPoints() {
        assertThat(policy.deltaFor(TrustCause.CERTIFICATE_EXPIRED)).isEqualTo(-10);
    }

    @Test
    void banThresholdIsForty() {
        assertThat(TrustPolicy.BAN_THRESHOLD).isEqualTo(40);
    }

    @Test
    void phaseThreeCausesAreNotDefinedYet() {
        assertThatThrownBy(() -> policy.deltaFor(TrustCause.AUDIT_CLOSED))
                .isInstanceOf(UnsupportedOperationException.class);
        assertThatThrownBy(() -> policy.deltaFor(TrustCause.RULE_VIOLATED))
                .isInstanceOf(UnsupportedOperationException.class);
    }
}
