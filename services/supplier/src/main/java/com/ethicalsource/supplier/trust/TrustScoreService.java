package com.ethicalsource.supplier.trust;

import static com.ethicalsource.platform.security.Role.AUDITOR;
import static com.ethicalsource.platform.security.Role.OFFICER;

import com.ethicalsource.platform.security.CurrentUser;
import com.ethicalsource.platform.web.NotFoundException;
import com.ethicalsource.supplier.supplier.SupplierRepository;
import com.ethicalsource.supplier.supplier.TrustCause;
import java.time.Clock;
import java.util.List;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.resilience.annotation.Retryable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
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
     * Applies the cause's delta once per sourceEventId. Retry advice is always outside the transaction advice,
     * and REQUIRES_NEW keeps each attempt out of the listener's transaction, so a retry reloads the supplier.
     */
    @Retryable(includes = OptimisticLockingFailureException.class, maxRetries = 4, delay = 20, jitter = 20,
            multiplier = 2, maxDelay = 500)
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void apply(String supplierId, TrustCause cause, String reason, UUID sourceEventId) {
        if (history.existsBySourceEvent(sourceEventId)) {
            log.info("Trust event {} already applied, skipping", sourceEventId);
            return;
        }
        var supplier = suppliers.findById(supplierId)
                .orElseThrow(() -> new NotFoundException("Unknown supplier " + supplierId));
        var adjustment = supplier.adjustTrust(policy.deltaFor(cause), reason, cause);
        if (!adjustment.changed()) {
            return;
        }
        suppliers.save(supplier);
        history.append(supplierId, adjustment.previousScore(), adjustment.newScore(), cause, reason, sourceEventId,
                clock.instant());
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
