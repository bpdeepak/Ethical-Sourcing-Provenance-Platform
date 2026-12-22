package com.ethicalsource.supplier.trust;

import static com.ethicalsource.platform.security.Role.AUDITOR;
import static com.ethicalsource.platform.security.Role.OFFICER;

import com.ethicalsource.platform.security.CurrentUser;
import com.ethicalsource.platform.web.NotFoundException;
import com.ethicalsource.supplier.supplier.SupplierRepository;
import com.ethicalsource.supplier.supplier.TrustInput;
import com.ethicalsource.supplier.supplier.TrustInput.RuleViolatedInput;
import java.time.Clock;
import java.util.List;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.resilience.annotation.Retryable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Applies trust adjustments and serves the history; the score moves only through here. */
@Service
public class TrustScoreService {

    private static final Logger log = LoggerFactory.getLogger(TrustScoreService.class);

    private final SupplierRepository suppliers;
    private final TrustHistory history;
    private final TrustPolicy policy;
    private final Clock clock;

    TrustScoreService(SupplierRepository suppliers, TrustHistory history, TrustPolicy policy, Clock clock) {
        this.suppliers = suppliers;
        this.history = history;
        this.policy = policy;
        this.clock = clock;
    }

    /**
     * Applies the input's delta once per sourceEventId; a clamped no-op still records the event as seen.
     * Retry advice is always outside the transaction advice, so each attempt is a fresh transaction on one connection and reloads the supplier.
     */
    @Retryable(includes = OptimisticLockingFailureException.class, maxRetries = 4, delay = 20, jitter = 20,
            multiplier = 2, maxDelay = 500)
    @Transactional
    public void apply(String supplierId, TrustInput input, String reason, UUID sourceEventId) {
        if (input instanceof RuleViolatedInput rule && !rule.affectsTrust()) {
            return;
        }
        if (history.existsBySourceEvent(sourceEventId)) {
            log.info("Trust event {} already applied, skipping", sourceEventId);
            return;
        }
        var supplier = suppliers.findById(supplierId)
                .orElseThrow(() -> new NotFoundException("Unknown supplier " + supplierId));
        var adjustment = supplier.adjustTrust(policy.deltaFor(input), reason, input.cause());
        if (adjustment.changed()) {
            suppliers.save(supplier);
        }
        history.append(supplierId, adjustment.previousScore(), adjustment.newScore(), input.cause(), reason,
                sourceEventId, clock.instant());
    }

    @Transactional(readOnly = true)
    public List<TrustChange> history(CurrentUser user, String supplierId) {
        user.requireSupplierOrAny(supplierId, OFFICER, AUDITOR);
        if (!suppliers.existsById(supplierId)) {
            throw new NotFoundException("Unknown supplier " + supplierId);
        }
        return history.newestFirst(supplierId);
    }
}
