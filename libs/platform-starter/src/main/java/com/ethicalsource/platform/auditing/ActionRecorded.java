package com.ethicalsource.platform.auditing;

import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.jspecify.annotations.Nullable;
import org.springframework.modulith.events.Externalized;

@Externalized("actions.events.v1::#{subjectId()}")
public record ActionRecorded(UUID eventId, Instant occurredAt, String actorId, List<String> actorRoles,
        @Nullable String actorSupplierId, String action, String subjectType, String subjectId) {

    /** The contract payload: everything the envelope does not already carry. */
    public Map<String, Object> payload() {
        var payload = new LinkedHashMap<String, Object>(); // Map.of rejects the null supplier id
        payload.put("actorId", actorId);
        payload.put("actorRoles", actorRoles);
        payload.put("actorSupplierId", actorSupplierId);
        payload.put("action", action);
        payload.put("subjectType", subjectType);
        payload.put("subjectId", subjectId);
        return payload;
    }
}
