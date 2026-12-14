package com.ethicalsource.compliance.views;

import java.sql.SQLException;
import java.time.Instant;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

/** Reads and writes the supplier and certificate views. */
@Component
public class ViewQueries {

    private final JdbcClient jdbc;

    ViewQueries(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    public Optional<SupplierView> supplier(String id) {
        return jdbc.sql("SELECT supplier_id, name, status, trust_score, last_event_at FROM supplier_view WHERE supplier_id = :id")
                .param("id", id)
                .query((rs, n) -> new SupplierView(rs.getString("supplier_id"), rs.getString("name"),
                        rs.getString("status"), rs.getInt("trust_score"),
                        rs.getObject("last_event_at", OffsetDateTime.class).toInstant()))
                .optional();
    }

    /** Valid certificates whose validity ends before the given date, soonest first. */
    public List<CertificateView> certificatesExpiringBefore(LocalDate date) {
        return jdbc.sql("""
                SELECT certificate_id, supplier_id, standard, materials, valid_to, status FROM certificate_view
                WHERE status = 'VALID' AND valid_to < :date ORDER BY valid_to, certificate_id""")
                .param("date", date)
                .query((rs, n) -> new CertificateView(UUID.fromString(rs.getString("certificate_id")),
                        rs.getString("supplier_id"), rs.getString("standard"), materials(rs.getArray("materials")),
                        rs.getObject("valid_to", LocalDate.class), rs.getString("status")))
                .list();
    }

    void insertSupplier(String id, String name, Instant at) {
        jdbc.sql("""
                INSERT INTO supplier_view (supplier_id, name, status, trust_score, last_event_at)
                VALUES (:id, :name, 'PENDING', 70, :at) ON CONFLICT DO NOTHING""")
                .param("id", id).param("name", name).param("at", utc(at)).update();
    }

    void setStatus(String id, String status, Instant at) {
        jdbc.sql("UPDATE supplier_view SET status = :status, last_event_at = :at WHERE supplier_id = :id AND last_event_at < :at")
                .param("id", id).param("status", status).param("at", utc(at)).update();
    }

    void setTrustScore(String id, int score, Instant at) {
        jdbc.sql("UPDATE supplier_view SET trust_score = :score, last_event_at = :at WHERE supplier_id = :id AND last_event_at < :at")
                .param("id", id).param("score", score).param("at", utc(at)).update();
    }

    void upsertCertificate(UUID id, String supplierId, String standard, List<String> materials, LocalDate validTo,
            String status) {
        jdbc.sql("""
                INSERT INTO certificate_view (certificate_id, supplier_id, standard, materials, valid_to, status)
                VALUES (:id, :supplier, :standard, :materials, :validTo, :status)
                ON CONFLICT (certificate_id) DO UPDATE SET supplier_id = :supplier, standard = :standard,
                    materials = :materials, valid_to = :validTo, status = :status""")
                .param("id", id.toString()).param("supplier", supplierId).param("standard", standard)
                .param("materials", materials.toArray(String[]::new)).param("validTo", validTo).param("status", status)
                .update();
    }

    /** Keeps the materials the verified event recorded; an expiry event does not carry them. */
    void expireCertificate(UUID id, String supplierId, String standard, LocalDate validTo) {
        jdbc.sql("""
                INSERT INTO certificate_view (certificate_id, supplier_id, standard, valid_to, status)
                VALUES (:id, :supplier, :standard, :validTo, 'EXPIRED')
                ON CONFLICT (certificate_id) DO UPDATE SET status = 'EXPIRED'""")
                .param("id", id.toString()).param("supplier", supplierId).param("standard", standard)
                .param("validTo", validTo).update();
    }

    private static OffsetDateTime utc(Instant at) {
        return at.atOffset(ZoneOffset.UTC);
    }

    private static List<String> materials(java.sql.Array array) throws SQLException {
        return array == null ? List.of() : List.of((String[]) array.getArray());
    }
}
