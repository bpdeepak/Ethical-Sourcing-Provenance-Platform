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
        return jdbc.sql("SELECT supplier_id, name, status, trust_score, GREATEST(status_event_at, score_event_at) AS last_event_at FROM supplier_view WHERE supplier_id = :id")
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

    /** Row lock on the certificate, held until the caller's transaction ends. */
    public void lockCertificate(UUID certificateId) {
        jdbc.sql("SELECT 1 FROM certificate_view WHERE certificate_id = :id FOR UPDATE")
                .param("id", certificateId.toString()).query(Integer.class).optional();
    }

    /** Registered always names the row but only sets PENDING and 70 where nothing newer has landed. */
    void register(String id, String name, Instant at) {
        jdbc.sql("""
                INSERT INTO supplier_view (supplier_id, name, status_event_at, score_event_at)
                VALUES (:id, :name, :at, :at)
                ON CONFLICT (supplier_id) DO UPDATE SET
                    name = EXCLUDED.name,
                    status = CASE WHEN supplier_view.status_event_at < :at THEN 'PENDING' ELSE supplier_view.status END,
                    status_event_at = GREATEST(supplier_view.status_event_at, :at),
                    trust_score = CASE WHEN supplier_view.score_event_at < :at THEN 70 ELSE supplier_view.trust_score END,
                    score_event_at = GREATEST(supplier_view.score_event_at, :at)""")
                .param("id", id).param("name", name).param("at", utc(at)).update();
    }

    void setStatus(String id, String status, Instant at) {
        jdbc.sql("""
                INSERT INTO supplier_view (supplier_id, status, status_event_at) VALUES (:id, :status, :at)
                ON CONFLICT (supplier_id) DO UPDATE SET status = EXCLUDED.status, status_event_at = EXCLUDED.status_event_at
                WHERE supplier_view.status_event_at <= EXCLUDED.status_event_at""")
                .param("id", id).param("status", status).param("at", utc(at)).update();
    }

    void setTrustScore(String id, int score, Instant at) {
        jdbc.sql("""
                INSERT INTO supplier_view (supplier_id, trust_score, score_event_at) VALUES (:id, :score, :at)
                ON CONFLICT (supplier_id) DO UPDATE SET trust_score = EXCLUDED.trust_score, score_event_at = EXCLUDED.score_event_at
                WHERE supplier_view.score_event_at <= EXCLUDED.score_event_at""")
                .param("id", id).param("score", score).param("at", utc(at)).update();
    }

    /** Expired is terminal: a verification arriving later only fills what an expiry row lacks. */
    void upsertCertificate(UUID id, String supplierId, String standard, List<String> materials, LocalDate validTo,
            String status) {
        jdbc.sql("""
                INSERT INTO certificate_view (certificate_id, supplier_id, standard, materials, valid_to, status)
                VALUES (:id, :supplier, :standard, :materials, :validTo, :status)
                ON CONFLICT (certificate_id) DO UPDATE SET
                    supplier_id = CASE WHEN certificate_view.status = 'EXPIRED' THEN certificate_view.supplier_id ELSE :supplier END,
                    standard = CASE WHEN certificate_view.status = 'EXPIRED' THEN certificate_view.standard ELSE :standard END,
                    valid_to = CASE WHEN certificate_view.status = 'EXPIRED' THEN certificate_view.valid_to ELSE :validTo END,
                    materials = CASE WHEN certificate_view.status <> 'EXPIRED' OR cardinality(certificate_view.materials) = 0
                                     THEN :materials ELSE certificate_view.materials END""")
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
