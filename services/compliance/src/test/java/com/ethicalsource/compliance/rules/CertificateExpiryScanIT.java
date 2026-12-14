package com.ethicalsource.compliance.rules;

import static org.assertj.core.api.Assertions.assertThat;

import com.ethicalsource.compliance.ComplianceIT;
import java.time.LocalDate;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

class CertificateExpiryScanIT extends ComplianceIT {

    @Autowired CertificateExpiryScan scan;

    private void certificate(UUID id, String status, int daysFromToday) {
        jdbc.sql("""
                INSERT INTO certificate_view (certificate_id, supplier_id, standard, materials, valid_to, status)
                VALUES (:id, 'sup-1', 'GOTS', ARRAY['COTTON'], :to, :status)""")
                .param("id", id.toString()).param("to", LocalDate.now().plusDays(daysFromToday))
                .param("status", status).update();
    }

    private int count(String table) {
        return jdbc.sql("SELECT count(*) FROM " + table).query(Integer.class).single();
    }

    @Test
    void expiringCertificateRaisesOneAlertAcrossRepeatedRuns() {
        jdbc.sql("INSERT INTO supplier_view (supplier_id, name) VALUES ('sup-1', 'Acme')").update();
        certificate(UUID.randomUUID(), "VALID", 10);
        certificate(UUID.randomUUID(), "VALID", 60);
        certificate(UUID.randomUUID(), "EXPIRED", 5);

        assertThat(scan.run()).isEqualTo(1);
        assertThat(count("rule_violation")).isEqualTo(1);
        assertThat(count("alert")).isEqualTo(1);

        assertThat(scan.run()).isEqualTo(1);
        assertThat(count("rule_violation")).isEqualTo(2);
        assertThat(count("alert")).isEqualTo(1);
    }

    @Test
    void doesNothingWhenNoExpiryRuleIsEnabled() {
        jdbc.sql("UPDATE rule SET enabled = false WHERE id = :id").param("id", EXPIRY_RULE).update();
        certificate(UUID.randomUUID(), "VALID", 1);

        assertThat(scan.run()).isZero();
        assertThat(count("rule_violation")).isZero();
    }
}
