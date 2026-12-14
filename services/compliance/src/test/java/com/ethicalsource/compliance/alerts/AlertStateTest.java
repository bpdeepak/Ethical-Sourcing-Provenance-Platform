package com.ethicalsource.compliance.alerts;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.ethicalsource.compliance.rules.Severity;
import com.ethicalsource.platform.web.ConflictException;
import java.time.Instant;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class AlertStateTest {

    private static final Instant T0 = Instant.parse("2026-12-14T09:00:00Z");
    private static final Instant T1 = T0.plusSeconds(60);

    private static Alert open() {
        return Alert.open(UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID(), "SUP-1", Severity.HIGH, "t",
                "SUP-1", T0);
    }

    @Test
    void openToAcknowledgedToResolved() {
        var alert = open();
        alert.acknowledge("u1", null, T1);
        assertThat(alert.status()).isEqualTo(AlertStatus.ACKNOWLEDGED);
        assertThat(alert.updatedBy()).isEqualTo("u1");
        assertThat(alert.updatedAt()).isEqualTo(T1);

        alert.resolve("u2", "fixed", T1.plusSeconds(1));
        assertThat(alert.status()).isEqualTo(AlertStatus.RESOLVED);
        assertThat(alert.note()).isEqualTo("fixed");
        assertThat(alert.updatedBy()).isEqualTo("u2");
    }

    @Test
    void resolvedAlertCannotBeAcknowledged() {
        var alert = open();
        alert.resolve("u1", "done", T1);
        assertThatThrownBy(() -> alert.acknowledge("u1", null, T1))
                .isInstanceOf(ConflictException.class)
                .hasMessageContaining("RESOLVED");
        assertThat(alert.status()).isEqualTo(AlertStatus.RESOLVED);
    }

    @Test
    void dismissFromOpenIsAllowedAndTerminal() {
        var alert = open();
        alert.dismiss("u1", "false alarm", T1);
        assertThat(alert.status()).isEqualTo(AlertStatus.DISMISSED);
        assertThatThrownBy(() -> alert.resolve("u1", "x", T1)).isInstanceOf(ConflictException.class);
        assertThatThrownBy(() -> alert.dismiss("u1", "x", T1)).isInstanceOf(ConflictException.class);
    }

    @Test
    void acknowledgingTwiceIsRejected() {
        var alert = open();
        alert.acknowledge("u1", null, T1);
        assertThatThrownBy(() -> alert.acknowledge("u1", null, T1)).isInstanceOf(ConflictException.class);
    }
}
