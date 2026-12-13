package com.ethicalsource.supplier.directory;

import static com.ethicalsource.platform.security.Role.AUDITOR;
import static com.ethicalsource.platform.security.Role.OFFICER;
import static com.ethicalsource.platform.security.Role.SUPPLIER;

import com.ethicalsource.platform.security.CurrentUser;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Public-facing supplier names and sites; approved and banned only so old trace steps keep their names. */
@Service
public class DirectoryQueries {

    public static final int MAX_ENTRIES = 200;
    public static final int MAX_IDS = 100;

    private final JdbcClient jdbc;

    DirectoryQueries(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    @Transactional(readOnly = true)
    public List<DirectoryEntry> list(CurrentUser user, String q, List<String> ids) {
        user.requireAny(OFFICER, SUPPLIER, AUDITOR);
        // Escape LIKE wildcards so q is a literal substring, as SupplierService.list does.
        String pattern = q == null || q.isBlank() ? null
                : "%" + q.strip().toLowerCase().replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_") + "%";
        // Blank ids are dropped; if none remain the filter is off rather than matching nothing.
        var cleaned = ids == null ? List.<String>of()
                : ids.stream().map(String::strip).filter(id -> !id.isEmpty()).toList();
        String[] idArray = cleaned.isEmpty() ? null : cleaned.toArray(String[]::new);
        var entries = new LinkedHashMap<String, DirectoryEntry>();
        jdbc.sql("""
                SELECT s.id, s.name, s.country, st.id AS site_id, st.name AS site_name, st.kind,
                       st.latitude, st.longitude
                FROM (SELECT id, name, country FROM supplier
                      WHERE status IN ('APPROVED', 'BANNED')
                        AND (:pattern::text IS NULL OR lower(name) LIKE :pattern)
                        AND (:ids::text[] IS NULL OR id = ANY(:ids::text[]))
                      ORDER BY name, id LIMIT :limit) s
                LEFT JOIN site st ON st.supplier_id = s.id
                ORDER BY s.name, s.id, st.name, st.id""")
                .param("pattern", pattern).param("ids", idArray).param("limit", MAX_ENTRIES)
                .query(rs -> {
                    var id = rs.getString("id");
                    var name = rs.getString("name");
                    var country = rs.getString("country");
                    var entry = entries.computeIfAbsent(id,
                            key -> new DirectoryEntry(key, name, country, new ArrayList<>()));
                    var siteId = rs.getObject("site_id", UUID.class);
                    if (siteId != null) {
                        entry.sites().add(new DirectorySite(siteId, rs.getString("site_name"),
                                rs.getString("kind"), rs.getBigDecimal("latitude"),
                                rs.getBigDecimal("longitude")));
                    }
                });
        return List.copyOf(entries.values());
    }
}
