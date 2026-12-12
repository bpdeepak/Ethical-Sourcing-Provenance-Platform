package com.ethicalsource.contracts;

import java.time.Instant;
import java.util.UUID;
import org.jspecify.annotations.Nullable;

/** Versioned wrapper for every event on the bus; {@code subject} is the aggregate id and Kafka key. */
public record EventEnvelope<T>(
        UUID eventId,
        String type,
        int version,
        Instant occurredAt,
        @Nullable String traceparent,
        String producer,
        String subject,
        T payload) {}
