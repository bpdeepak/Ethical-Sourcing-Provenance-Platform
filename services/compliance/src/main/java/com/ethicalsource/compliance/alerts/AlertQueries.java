package com.ethicalsource.compliance.alerts;

import com.ethicalsource.compliance.rules.RuleTypeCode;
import com.ethicalsource.compliance.rules.Severity;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.jspecify.annotations.Nullable;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;
import tools.jackson.core.JacksonException;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.ObjectMapper;

/** Read side of alerts: joins the rule and the supplier view, which the aggregate does not carry. */
@Component
public class AlertQueries {

    public record AlertRow(UUID id, UUID ruleId, RuleTypeCode ruleType, String supplierId, @Nullable String supplierName,
            Severity severity, String title, AlertStatus status, @Nullable String note, Instant raisedAt,
            Instant updatedAt, @Nullable String updatedBy, long version) {}

    public record ViolationRow(UUID id, Instant occurredAt, Map<String, Object> evidence) {}

    private static final String SELECT = """
            SELECT a.id, a.rule_id, r.type AS rule_type, a.supplier_id, s.name AS supplier_name, a.severity, a.title,
                   a.status, a.note, a.raised_at, a.updated_at, a.updated_by, a.version
            FROM alert a
            JOIN rule r ON r.id = a.rule_id
            LEFT JOIN supplier_view s ON s.supplier_id = a.supplier_id""";

    private static final String FILTER = """
            WHERE (:status::text IS NULL OR a.status = :status)
              AND (:severity::text IS NULL OR a.severity = :severity)
              AND (:supplier::text IS NULL OR a.supplier_id = :supplier)""";

    private static final TypeReference<Map<String, Object>> MAP = new TypeReference<>() {};

    private final JdbcClient jdbc;
    private final ObjectMapper json;

    AlertQueries(JdbcClient jdbc, ObjectMapper json) {
        this.jdbc = jdbc;
        this.json = json;
    }

    Page<AlertRow> list(@Nullable AlertStatus status, @Nullable Severity severity, @Nullable String supplierId,
            int page, int size) {
        var statusName = status == null ? null : status.name();
        var severityName = severity == null ? null : severity.name();
        long total = jdbc.sql("SELECT count(*) FROM alert a " + FILTER)
                .param("status", statusName).param("severity", severityName).param("supplier", supplierId)
                .query(Long.class).single();
        var rows = jdbc.sql(SELECT + " " + FILTER + " ORDER BY a.raised_at DESC, a.id LIMIT :limit OFFSET :offset")
                .param("status", statusName).param("severity", severityName).param("supplier", supplierId)
                .param("limit", size).param("offset", (long) page * size)
                .query(AlertQueries::row).list();
        return new PageImpl<>(rows, PageRequest.of(page, size), total);
    }

    Optional<AlertRow> find(UUID id) {
        return jdbc.sql(SELECT + " WHERE a.id = :id").param("id", id).query(AlertQueries::row).optional();
    }

    List<ViolationRow> violations(UUID alertId) {
        return jdbc.sql("""
                SELECT id, occurred_at, evidence::text AS evidence FROM rule_violation
                WHERE alert_id = :alert ORDER BY occurred_at, id""")
                .param("alert", alertId)
                .query((rs, n) -> new ViolationRow(rs.getObject("id", UUID.class),
                        rs.getObject("occurred_at", java.time.OffsetDateTime.class).toInstant(),
                        evidence(rs.getString("evidence"))))
                .list();
    }

    private Map<String, Object> evidence(String text) {
        try {
            return json.readValue(text, MAP);
        } catch (JacksonException e) {
            throw new IllegalStateException("Stored evidence is not valid JSON", e);
        }
    }

    private static AlertRow row(ResultSet rs, int n) throws SQLException {
        return new AlertRow(rs.getObject("id", UUID.class), rs.getObject("rule_id", UUID.class),
                RuleTypeCode.valueOf(rs.getString("rule_type")), rs.getString("supplier_id"),
                rs.getString("supplier_name"), Severity.valueOf(rs.getString("severity")), rs.getString("title"),
                AlertStatus.valueOf(rs.getString("status")), rs.getString("note"),
                rs.getObject("raised_at", java.time.OffsetDateTime.class).toInstant(),
                rs.getObject("updated_at", java.time.OffsetDateTime.class).toInstant(),
                rs.getString("updated_by"), rs.getLong("version"));
    }
}
