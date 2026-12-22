package com.ethicalsource.compliance;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.dao.DataIntegrityViolationException;

class ComplianceSchemaIT extends ComplianceIT {

    @Test
    void seedsOneEnabledRulePerType() {
        var types = jdbc.sql("SELECT type FROM rule WHERE enabled ORDER BY type").query(String.class).list();
        assertThat(types).containsExactly("CERTIFICATE_EXPIRING", "SUPPLIER_BANNED", "TRUST_SCORE_BELOW", "YIELD_EXCEEDED");
    }

    @Test
    void seedsTheDemoYieldChain() {
        var max = jdbc.sql("""
                SELECT max_yield FROM yield_reference
                WHERE input_material = 'FABRIC' AND output_material = 'GARMENT' AND input_unit = 'm' AND output_unit = 'pcs'""")
                .query(java.math.BigDecimal.class).single();
        assertThat(max).isEqualByComparingTo("0.83");
        assertThat(jdbc.sql("SELECT count(*) FROM yield_reference").query(Integer.class).single()).isEqualTo(6);
    }

    @Test
    void allowsOnlyOneLiveAlertPerRuleAndKey() {
        insertAlert("OPEN");
        assertThatThrownBy(() -> insertAlert("ACKNOWLEDGED")).isInstanceOf(DataIntegrityViolationException.class);
    }

    @Test
    void allowsANewAlertOnceTheFirstIsResolved() {
        insertAlert("RESOLVED");
        insertAlert("OPEN");
        assertThat(jdbc.sql("SELECT count(*) FROM alert").query(Integer.class).single()).isEqualTo(2);
    }

    @Test
    void rejectsBadEnumValues() {
        assertThatThrownBy(() -> insertAlert("BOGUS")).isInstanceOf(DataIntegrityViolationException.class);
        assertThatThrownBy(() -> insertAudit("lower")).isInstanceOf(DataIntegrityViolationException.class);
    }

    @Test
    void deletingAnAuditCascadesToItsFindings() {
        var auditId = insertAudit("SA8000");
        jdbc.sql("""
                INSERT INTO finding (id, audit_id, category, severity, description, recorded_at)
                VALUES (:id, :audit, 'LABOUR', 'MAJOR', 'overtime', now())""")
                .param("id", UUID.randomUUID()).param("audit", auditId).update();
        jdbc.sql("DELETE FROM audit WHERE id = :id").param("id", auditId).update();
        assertThat(jdbc.sql("SELECT count(*) FROM finding").query(Integer.class).single()).isZero();
    }

    @Test
    void resetKeepsTheSeedButDropsExtraRules() {
        jdbc.sql("""
                INSERT INTO rule (id, type, name, severity, created_at, updated_at)
                VALUES (:id, 'SUPPLIER_BANNED', 'extra', 'LOW', now(), now())""").param("id", UUID.randomUUID()).update();
        assertThat(jdbc.sql("SELECT count(*) FROM rule").query(Integer.class).single()).isEqualTo(5);
    }

    @Test
    void ruleSeedIsRestoredAfterTheExtraRuleTest() {
        assertThat(jdbc.sql("SELECT count(*) FROM rule").query(Integer.class).single()).isEqualTo(4);
    }

    @Test
    void indexesViolationsByRuleAndKey() {
        var indexes = jdbc.sql("SELECT indexdef FROM pg_indexes WHERE tablename = 'rule_violation'")
                .query(String.class).list();
        assertThat(indexes).anySatisfy(i -> assertThat(i).endsWith("(rule_id, dedupe_key)"));
    }

    private UUID insertAudit(String standard) {
        var id = UUID.randomUUID();
        jdbc.sql("""
                INSERT INTO audit (id, supplier_id, standard, scope, auditor_id, due_date, status, created_at, updated_at)
                VALUES (:id, 's1', :standard, 'scope', 'a1', current_date, 'SCHEDULED', now(), now())""")
                .param("id", id).param("standard", standard).update();
        return id;
    }

    private void insertAlert(String status) {
        var violation = UUID.randomUUID();
        jdbc.sql("""
                INSERT INTO rule_violation (id, rule_id, rule_version, params_snapshot, supplier_id, source_event_id,
                                            dedupe_key, affects_trust, occurred_at)
                VALUES (:id, :rule, 0, '{}'::jsonb, 's1', :event, 'k', false, now())""")
                .param("id", violation).param("rule", YIELD_RULE).param("event", UUID.randomUUID()).update();
        jdbc.sql("""
                INSERT INTO alert (id, rule_id, violation_id, supplier_id, severity, title, dedupe_key, status, raised_at, updated_at)
                VALUES (:id, :rule, :violation, 's1', 'LOW', 't', 'k', :status, now(), now())""")
                .param("id", UUID.randomUUID()).param("rule", YIELD_RULE).param("violation", violation)
                .param("status", status).update();
    }
}
