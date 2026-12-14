package com.ethicalsource.compliance.alerts;

import static org.assertj.core.api.Assertions.assertThat;

import com.ethicalsource.compliance.ComplianceIT;
import com.ethicalsource.compliance.rules.ParamsJson;
import com.ethicalsource.compliance.rules.RuleHit;
import com.ethicalsource.compliance.rules.RuleService;
import com.ethicalsource.compliance.rules.Violation;
import com.ethicalsource.compliance.rules.ViolationRepository;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.transaction.support.TransactionTemplate;

class AlertDedupeIT extends ComplianceIT {

    @Autowired AlertRaiser raiser;
    @Autowired RuleService rules;
    @Autowired ViolationRepository violations;
    @Autowired TransactionTemplate tx;

    @Test
    void concurrentRaise() throws Exception {
        var rule = rules.get(TRUST_RULE);
        int threads = 8;
        var barrier = new CyclicBarrier(threads);
        var alertIds = new ArrayList<UUID>();
        try (var pool = Executors.newFixedThreadPool(threads)) {
            var results = new ArrayList<Future<UUID>>();
            for (int i = 0; i < threads; i++) {
                results.add(pool.submit(() -> {
                    var hit = new RuleHit("SUP-301", "SUP-301", "t", Map.of());
                    var v = Violation.record(rule, false, hit, "Acme trust score fell below 50",
                            new ParamsJson("{}"), UUID.randomUUID(), Instant.now());
                    barrier.await();
                    return tx.execute(status -> {
                        violations.save(v);
                        return raiser.raiseOrLink(v).id();
                    });
                }));
            }
            for (var f : results) {
                alertIds.add(f.get());
            }
        }

        assertThat(alertIds).containsOnly(alertIds.getFirst());
        assertThat(jdbc.sql("SELECT count(*) FROM alert WHERE rule_id = :r").param("r", TRUST_RULE)
                .query(Integer.class).single()).isEqualTo(1);
        assertThat(jdbc.sql("SELECT count(*) FROM rule_violation WHERE alert_id = :a").param("a", alertIds.getFirst())
                .query(Integer.class).single()).isEqualTo(threads);
    }
}
