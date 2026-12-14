package com.ethicalsource.compliance.audits;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.ethicalsource.platform.web.ConflictException;
import com.ethicalsource.platform.web.NotFoundException;
import com.ethicalsource.platform.web.PlatformException;
import java.time.Instant;
import java.time.LocalDate;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class AuditTest {

    private static final Instant T0 = Instant.parse("2026-12-14T09:00:00Z");
    private static final Instant T1 = T0.plusSeconds(60);

    private static Audit scheduled() {
        return Audit.schedule(UUID.randomUUID(), "SUP-001", null, "SMETA", "Mill labour practices", "auditor-1",
                LocalDate.parse("2026-12-20"), T0);
    }

    private static Audit inProgress() {
        var audit = scheduled();
        audit.start("auditor-1", T1);
        return audit;
    }

    private static void finding(Audit audit, FindingSeverity severity) {
        audit.addFinding("auditor-1", UUID.randomUUID(), FindingCategory.LABOUR, severity, "d", null, T1);
    }

    @Test
    void scheduledToInProgressToClosed() {
        var audit = inProgress();
        finding(audit, FindingSeverity.MINOR);
        audit.close("auditor-1", Outcome.PASSED, "fine", T1.plusSeconds(1));

        assertThat(audit.status()).isEqualTo(AuditStatus.CLOSED);
        assertThat(audit.outcome()).isEqualTo(Outcome.PASSED);
        assertThat(audit.summary()).isEqualTo("fine");
    }

    @Test
    void criticalFindingForbidsPassed() {
        var audit = inProgress();
        finding(audit, FindingSeverity.CRITICAL);

        assertThatThrownBy(() -> audit.close("auditor-1", Outcome.PASSED, "x", T1))
                .isInstanceOfSatisfying(PlatformException.class, e -> assertThat(e.errorType())
                        .isEqualTo("outcome-not-allowed"));
        audit.close("auditor-1", Outcome.FAILED, "x", T1);
        assertThat(audit.count(FindingSeverity.CRITICAL)).isEqualTo(1);
    }

    @Test
    void cancelWorksFromScheduledAndInProgressOnly() {
        var fromScheduled = scheduled();
        fromScheduled.cancel("no longer needed", T1);
        assertThat(fromScheduled.status()).isEqualTo(AuditStatus.CANCELLED);

        var fromInProgress = inProgress();
        fromInProgress.cancel("supplier closed", T1);
        assertThat(fromInProgress.status()).isEqualTo(AuditStatus.CANCELLED);

        var closed = inProgress();
        closed.close("auditor-1", Outcome.PASSED, "ok", T1);
        assertThatThrownBy(() -> closed.cancel("late", T1)).isInstanceOf(ConflictException.class);
    }

    @Test
    void wrongStateIsAnInvalidTransition() {
        var audit = scheduled();
        assertThatThrownBy(() -> audit.close("auditor-1", Outcome.FAILED, "x", T1)).isInstanceOf(ConflictException.class);
        assertThatThrownBy(() -> finding(audit, FindingSeverity.MINOR)).isInstanceOf(ConflictException.class);
        audit.start("auditor-1", T1);
        assertThatThrownBy(() -> audit.start("auditor-1", T1)).isInstanceOf(ConflictException.class);
    }

    @Test
    void findingsCanBeRemovedAndAreCappedAtFifty() {
        var audit = inProgress();
        var id = UUID.randomUUID();
        audit.addFinding("auditor-1", id, FindingCategory.OTHER, FindingSeverity.MAJOR, "d", "e", T1);
        audit.removeFinding("auditor-1", id, T1);
        assertThat(audit.findings()).isEmpty();

        for (int i = 0; i < 50; i++) {
            finding(audit, FindingSeverity.MINOR);
        }
        assertThatThrownBy(() -> finding(audit, FindingSeverity.MINOR))
                .isInstanceOfSatisfying(PlatformException.class, e -> assertThat(e.errorType())
                        .isEqualTo("validation-failed"));
    }

    @Test
    void onlyTheAssignedAuditorMayChangeFindingsOrClose() {
        var audit = inProgress();
        assertThatThrownBy(() -> audit.addFinding("other", UUID.randomUUID(), FindingCategory.OTHER,
                FindingSeverity.MINOR, "d", null, T1)).isInstanceOf(NotFoundException.class);
        assertThatThrownBy(() -> audit.removeFinding("other", UUID.randomUUID(), T1))
                .isInstanceOf(NotFoundException.class);
        assertThatThrownBy(() -> audit.close("other", Outcome.FAILED, "x", T1))
                .isInstanceOf(NotFoundException.class);
    }
}
