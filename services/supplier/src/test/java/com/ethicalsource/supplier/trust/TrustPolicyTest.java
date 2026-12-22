package com.ethicalsource.supplier.trust;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.ethicalsource.supplier.supplier.TrustInput.AuditClosedInput;
import com.ethicalsource.supplier.supplier.TrustInput.CertificateExpiredInput;
import com.ethicalsource.supplier.supplier.TrustInput.RuleViolatedInput;
import org.junit.jupiter.api.Test;

class TrustPolicyTest {

    private final TrustPolicy policy = new TrustPolicy();

    @Test
    void certificateExpiryCostsTenPoints() {
        assertThat(policy.deltaFor(new CertificateExpiredInput())).isEqualTo(-10);
    }

    @Test
    void banThresholdIsForty() {
        assertThat(TrustPolicy.BAN_THRESHOLD).isEqualTo(40);
    }

    @Test
    void passedAuditAddsFive() {
        assertThat(policy.deltaFor(new AuditClosedInput("PASSED", 3, 0, 0))).isEqualTo(5);
    }

    @Test
    void failedAuditWithoutMajorOrCriticalFindingsCostsTwenty() {
        assertThat(policy.deltaFor(new AuditClosedInput("FAILED", 0, 0, 0))).isEqualTo(-20);
    }

    @Test
    void failedAuditCostsMoreForMajorAndCriticalFindings() {
        assertThat(policy.deltaFor(new AuditClosedInput("FAILED", 0, 1, 1))).isEqualTo(-35);
    }

    @Test
    void failedAuditPenaltyIsFlooredAtFifty() {
        assertThat(policy.deltaFor(new AuditClosedInput("FAILED", 0, 0, 5))).isEqualTo(-50);
    }

    @Test
    void trustAffectingViolationsCostBySeverity() {
        assertThat(policy.deltaFor(new RuleViolatedInput("LOW", true))).isEqualTo(-2);
        assertThat(policy.deltaFor(new RuleViolatedInput("MEDIUM", true))).isEqualTo(-5);
        assertThat(policy.deltaFor(new RuleViolatedInput("HIGH", true))).isEqualTo(-10);
        assertThat(policy.deltaFor(new RuleViolatedInput("CRITICAL", true))).isEqualTo(-20);
    }

    @Test
    void violationThatDoesNotAffectTrustCostsNothing() {
        assertThat(policy.deltaFor(new RuleViolatedInput("CRITICAL", false))).isZero();
    }

    @Test
    void unknownSeverityIsRejected() {
        assertThatThrownBy(() -> policy.deltaFor(new RuleViolatedInput("EXTREME", true)))
                .isInstanceOf(IllegalArgumentException.class);
    }
}
