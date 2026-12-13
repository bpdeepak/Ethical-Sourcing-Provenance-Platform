package com.ethicalsource.supplier.trust;

import java.time.Duration;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.modulith.events.IncompleteEventPublications;
import org.springframework.modulith.events.ResubmissionOptions;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/** Re-runs trust listeners whose publication never completed; apply() dedupes by source event id. */
@Component
class StaleTrustEventsResubmitter {

    private static final Logger log = LoggerFactory.getLogger(StaleTrustEventsResubmitter.class);

    private final IncompleteEventPublications incomplete;
    private final Duration minAge;

    StaleTrustEventsResubmitter(IncompleteEventPublications incomplete,
            @Value("${esp.trust.resubmit.min-age:PT5M}") Duration minAge) {
        this.incomplete = incomplete;
        this.minAge = minAge;
    }

    @Scheduled(fixedDelayString = "${esp.trust.resubmit.interval:PT5M}",
            initialDelayString = "${esp.trust.resubmit.interval:PT5M}")
    void resubmit() {
        log.debug("Resubmitting incomplete event publications older than {}", minAge);
        incomplete.resubmitIncompletePublications(ResubmissionOptions.defaults().withMinAge(minAge));
    }
}
