package com.ethicalsource.notification.actions;

import com.ethicalsource.notification.actions.web.ActionResponse;
import com.ethicalsource.platform.events.IncomingEvent;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Clock;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.jspecify.annotations.Nullable;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;
import tools.jackson.databind.JsonNode;

/** The append-only action log. */
@Component
public class ActionLog {

    private final JdbcClient jdbc;
    private final Clock clock;

    ActionLog(JdbcClient jdbc, Clock clock) {
        this.jdbc = jdbc;
        this.clock = clock;
    }

    void add(IncomingEvent event) {
        var payload = event.payload();
        var supplierId = payload.get("actorSupplierId");
        // the table refuses updates, so a redelivery must do nothing
        jdbc.sql("""
                        INSERT INTO action_log (event_id, actor_id, actor_roles, actor_supplier_id, action,
                                                subject_type, subject_id, occurred_at, recorded_at)
                        VALUES (:eventId, :actorId, :actorRoles, :actorSupplierId, :action,
                                :subjectType, :subjectId, :occurredAt, :recordedAt)
                        ON CONFLICT (event_id) DO NOTHING""")
                .param("eventId", event.eventId())
                .param("actorId", payload.get("actorId").asString())
                .param("actorRoles", payload.get("actorRoles").valueStream().map(JsonNode::asString)
                        .toArray(String[]::new))
                .param("actorSupplierId", supplierId.isNull() ? null : supplierId.asString())
                .param("action", payload.get("action").asString())
                .param("subjectType", payload.get("subjectType").asString())
                .param("subjectId", payload.get("subjectId").asString())
                .param("occurredAt", event.occurredAt().atOffset(ZoneOffset.UTC))
                .param("recordedAt", clock.instant().atOffset(ZoneOffset.UTC))
                .update();
    }

    /** Newest first; a null filter is not applied. */
    public Page<ActionResponse> list(@Nullable String actorId, @Nullable String action,
            @Nullable String subjectType, @Nullable String subjectId, int page, int size) {
        // column names are fixed here; only the values come from the caller
        Map<String, Object> filters = new LinkedHashMap<>();
        if (actorId != null) {
            filters.put("actor_id", actorId);
        }
        if (action != null) {
            filters.put("action", action);
        }
        if (subjectType != null) {
            filters.put("subject_type", subjectType);
        }
        if (subjectId != null) {
            filters.put("subject_id", subjectId);
        }
        var where = new StringBuilder(" FROM action_log WHERE true");
        filters.keySet().forEach(c -> where.append(" AND ").append(c).append(" = :").append(c));

        var pageable = PageRequest.of(page, size);
        List<ActionResponse> rows = jdbc.sql("SELECT *" + where
                        + " ORDER BY occurred_at DESC, event_id DESC LIMIT :size OFFSET :offset")
                .params(filters)
                .param("size", size)
                .param("offset", pageable.getOffset())
                .query(ActionLog::map)
                .list();
        long total = jdbc.sql("SELECT count(*)" + where).params(filters).query(Long.class).single();
        return new PageImpl<>(rows, pageable, total);
    }

    private static ActionResponse map(ResultSet rs, int row) throws SQLException {
        return new ActionResponse(rs.getObject("event_id", UUID.class), rs.getString("actor_id"),
                List.of((String[]) rs.getArray("actor_roles").getArray()), rs.getString("actor_supplier_id"),
                rs.getString("action"), rs.getString("subject_type"), rs.getString("subject_id"),
                rs.getObject("occurred_at", OffsetDateTime.class).toInstant(),
                rs.getObject("recorded_at", OffsetDateTime.class).toInstant(), null);
    }
}
