package com.ethicalsource.compliance.inbox;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.ethicalsource.compliance.ComplianceIT;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.transaction.IllegalTransactionStateException;
import org.springframework.transaction.support.TransactionTemplate;

class ProcessedEventsIT extends ComplianceIT {

    @Autowired ProcessedEvents processed;
    @Autowired TransactionTemplate tx;

    @Test
    void firstSightIsNewAndRepeatIsNot() {
        var id = UUID.randomUUID();

        var results = tx.execute(s -> new boolean[] {processed.markIfNew("a", id), processed.markIfNew("a", id)});

        assertThat(results).containsExactly(true, false);
    }

    @Test
    void consumersDedupeIndependently() {
        var id = UUID.randomUUID();

        var results = tx.execute(s -> new boolean[] {processed.markIfNew("a", id), processed.markIfNew("b", id)});

        assertThat(results).containsExactly(true, true);
    }

    @Test
    void rolledBackMarkIsForgotten() {
        var id = UUID.randomUUID();
        tx.executeWithoutResult(s -> {
            processed.markIfNew("a", id);
            s.setRollbackOnly();
        });

        Boolean fresh = tx.execute(s -> processed.markIfNew("a", id));

        assertThat(fresh).isTrue();
    }

    @Test
    void refusesToRunWithoutATransaction() {
        assertThatThrownBy(() -> processed.markIfNew("a", UUID.randomUUID()))
                .isInstanceOf(IllegalTransactionStateException.class);
    }
}
