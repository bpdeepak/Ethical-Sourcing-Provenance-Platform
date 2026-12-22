package com.ethicalsource.compliance.audits;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.LocalDate;
import java.util.UUID;
import org.jspecify.annotations.Nullable;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

/** Read side of audits: lists with the supplier name, which the aggregate does not carry. */
@Component
public class AuditQueries {

    public record AuditRow(UUID id, String supplierId, @Nullable String supplierName, @Nullable String siteId,
            String standard, String scope, String auditorId, LocalDate dueDate, AuditStatus status,
            @Nullable Outcome outcome, @Nullable String summary, long version) {}

    private static final String FILTER = """
            WHERE (:status::text IS NULL OR a.status = :status)
              AND (:supplier::text IS NULL OR a.supplier_id = :supplier)
              AND (:scopeSupplier::text IS NULL OR a.supplier_id = :scopeSupplier)
              AND (:scopeAuditor::text IS NULL OR a.auditor_id = :scopeAuditor)""";

    private final JdbcClient jdbc;

    AuditQueries(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    /** The scope arguments narrow the list to what the caller may see; null means unrestricted. */
    Page<AuditRow> list(@Nullable AuditStatus status, @Nullable String supplierId, @Nullable String scopeSupplier,
            @Nullable String scopeAuditor, int page, int size) {
        var statusName = status == null ? null : status.name();
        long total = jdbc.sql("SELECT count(*) FROM audit a " + FILTER)
                .param("status", statusName).param("supplier", supplierId)
                .param("scopeSupplier", scopeSupplier).param("scopeAuditor", scopeAuditor)
                .query(Long.class).single();
        var rows = jdbc.sql("""
                SELECT a.id, a.supplier_id, s.name AS supplier_name, a.site_id, a.standard, a.scope, a.auditor_id,
                       a.due_date, a.status, a.outcome, a.summary, a.version
                FROM audit a LEFT JOIN supplier_view s ON s.supplier_id = a.supplier_id
                """ + FILTER + " ORDER BY a.created_at DESC, a.id LIMIT :limit OFFSET :offset")
                .param("status", statusName).param("supplier", supplierId)
                .param("scopeSupplier", scopeSupplier).param("scopeAuditor", scopeAuditor)
                .param("limit", size).param("offset", (long) page * size)
                .query(AuditQueries::row).list();
        return new PageImpl<>(rows, PageRequest.of(page, size), total);
    }

    static AuditRow of(Audit a, @Nullable String supplierName) {
        return new AuditRow(a.id(), a.supplierId(), supplierName, a.siteId(), a.standard(), a.scope(), a.auditorId(),
                a.dueDate(), a.status(), a.outcome(), a.summary(), a.version());
    }

    private static AuditRow row(ResultSet rs, int n) throws SQLException {
        var outcome = rs.getString("outcome");
        return new AuditRow(rs.getObject("id", UUID.class), rs.getString("supplier_id"), rs.getString("supplier_name"),
                rs.getString("site_id"), rs.getString("standard"), rs.getString("scope"), rs.getString("auditor_id"),
                rs.getObject("due_date", LocalDate.class), AuditStatus.valueOf(rs.getString("status")),
                outcome == null ? null : Outcome.valueOf(outcome), rs.getString("summary"), rs.getLong("version"));
    }
}
