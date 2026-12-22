package com.ethicalsource.compliance.events;

import com.ethicalsource.compliance.inbox.ProcessedEvents;
import com.ethicalsource.compliance.rules.RuleContext.LedgerTransform;
import com.ethicalsource.compliance.rules.RuleEngine;
import com.ethicalsource.contracts.EventTypes;
import com.ethicalsource.platform.events.IncomingEvent;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Marks a ledger event processed and evaluates its rules in one transaction. */
@Service
class ProvenanceEventsProcessor {

    static final String CONSUMER = "provenance-events";

    private static final Logger log = LoggerFactory.getLogger(ProvenanceEventsProcessor.class);

    private final ProcessedEvents processed;
    private final RuleEngine engine;

    ProvenanceEventsProcessor(ProcessedEvents processed, RuleEngine engine) {
        this.processed = processed;
        this.engine = engine;
    }

    @Transactional
    void apply(IncomingEvent event) {
        if (!processed.markIfNew(CONSUMER, event.eventId())) {
            log.debug("Skipping already processed event {}", event.eventId());
            return;
        }
        if (EventTypes.LEDGER_EVENT_RECORDED.equals(event.type())
                && "TRANSFORM".equals(event.payload().path("ledgerType").asString(""))) {
            engine.evaluate(new LedgerTransform(event), event.eventId());
        }
    }
}
