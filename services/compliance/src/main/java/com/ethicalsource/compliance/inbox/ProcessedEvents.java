package com.ethicalsource.compliance.inbox;

import java.time.Clock;
import java.time.ZoneOffset;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/** Records which events a consumer has handled, so redelivery is a no-op. */
@Component
public class ProcessedEvents {

    private final JdbcClient jdbc;
    private final Clock clock;

    ProcessedEvents(JdbcClient jdbc, Clock clock) {
        this.jdbc = jdbc;
        this.clock = clock;
    }

    /** True when this consumer has not seen the event; MANDATORY so the mark commits with the handler's effects. */
    @Transactional(propagation = Propagation.MANDATORY)
    public boolean markIfNew(String consumer, UUID eventId) {
        return jdbc.sql("""
                INSERT INTO processed_event (consumer, event_id, processed_at) VALUES (:consumer, :id, :at)
                ON CONFLICT DO NOTHING""")
                .param("consumer", consumer).param("id", eventId).param("at", clock.instant().atOffset(ZoneOffset.UTC))
                .update() == 1;
    }
}
