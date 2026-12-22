package com.ethicalsource.compliance.rules;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.ethicalsource.compliance.ComplianceIT;
import com.ethicalsource.compliance.alerts.events.AlertRaised;
import com.ethicalsource.compliance.rules.events.RuleViolated;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.UUID;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.test.context.event.ApplicationEvents;
import org.springframework.test.context.event.RecordApplicationEvents;

@RecordApplicationEvents
class CertificateExpiryScanIT extends ComplianceIT {

    @Autowired CertificateExpiryScan scan;
    @Autowired ApplicationEvents events;

    private void certificate(UUID id, String status, int daysFromToday) {
        jdbc.sql("""
                INSERT INTO certificate_view (certificate_id, supplier_id, standard, materials, valid_to, status)
                VALUES (:id, 'sup-1', 'GOTS', ARRAY['COTTON'], :to, :status)""")
                .param("id", id.toString()).param("to", LocalDate.now(ZoneOffset.UTC).plusDays(daysFromToday))
                .param("status", status).update();
    }

    private int count(String table) {
        return jdbc.sql("SELECT count(*) FROM " + table).query(Integer.class).single();
    }

    private void assertRecordedOnce() {
        assertThat(count("rule_violation")).isEqualTo(1);
        assertThat(count("alert")).isEqualTo(1);
        assertThat(events.stream(RuleViolated.class)).hasSize(1);
        assertThat(events.stream(AlertRaised.class)).hasSize(1);
    }

    @Test
    void repeatedRunsRecordAnExpiringCertificateOnce() {
        jdbc.sql("INSERT INTO supplier_view (supplier_id, name) VALUES ('sup-1', 'Acme')").update();
        certificate(UUID.randomUUID(), "VALID", 10);
        certificate(UUID.randomUUID(), "VALID", 60);
        certificate(UUID.randomUUID(), "EXPIRED", 5);

        assertThat(scan.run()).isEqualTo(1);
        assertRecordedOnce();

        assertThat(scan.run()).isZero();
        assertRecordedOnce();
    }

    @ParameterizedTest
    @ValueSource(strings = {"resolve", "dismiss"})
    void aClosedAlertDoesNotComeBackAtTheNextRun(String action) throws Exception {
        certificate(UUID.randomUUID(), "VALID", 10);
        scan.run();
        var alertId = jdbc.sql("SELECT id FROM alert").query(UUID.class).single();
        mvc.perform(post("/api/compliance/alerts/" + alertId + "/" + action).with(officer())
                .contentType(MediaType.APPLICATION_JSON).content("{\"version\":0,\"note\":\"renewal agreed\"}"))
                .andExpect(status().isOk());

        assertThat(scan.run()).isZero();
        assertRecordedOnce();
    }

    @Test
    void overlappingRunsRecordEachCertificateOnce() throws Exception {
        for (int i = 0; i < 20; i++) {
            certificate(UUID.randomUUID(), "VALID", 10);
        }
        var start = new CyclicBarrier(4);
        var recorded = 0;
        try (var pool = Executors.newFixedThreadPool(4)) {
            var runs = new ArrayList<Future<Integer>>();
            for (int i = 0; i < 4; i++) {
                runs.add(pool.submit(() -> {
                    start.await();
                    return scan.run();
                }));
            }
            for (var run : runs) {
                recorded += run.get();
            }
        }

        assertThat(recorded).isEqualTo(20);
        assertThat(count("rule_violation")).isEqualTo(20);
        assertThat(count("alert")).isEqualTo(20);
    }

    @Test
    void doesNothingWhenNoExpiryRuleIsEnabled() {
        jdbc.sql("UPDATE rule SET enabled = false WHERE id = :id").param("id", EXPIRY_RULE).update();
        certificate(UUID.randomUUID(), "VALID", 1);

        assertThat(scan.run()).isZero();
        assertThat(count("rule_violation")).isZero();
    }
}
