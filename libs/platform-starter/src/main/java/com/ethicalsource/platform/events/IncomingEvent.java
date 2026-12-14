package com.ethicalsource.platform.events;

import java.time.Instant;
import java.util.UUID;
import tools.jackson.databind.JsonNode;

/** A validated event envelope as received from the bus. */
public record IncomingEvent(UUID eventId, String type, int version, Instant occurredAt, String subject, JsonNode payload) {}
