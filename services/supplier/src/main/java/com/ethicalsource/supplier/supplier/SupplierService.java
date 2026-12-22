package com.ethicalsource.supplier.supplier;

import static com.ethicalsource.platform.security.Role.AUDITOR;
import static com.ethicalsource.platform.security.Role.OFFICER;

import com.ethicalsource.platform.auditing.Audited;
import com.ethicalsource.platform.security.CurrentUser;
import com.ethicalsource.platform.web.NotFoundException;
import com.ethicalsource.supplier.supplier.web.SupplierSummary;
import java.math.BigDecimal;
import java.util.UUID;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Supplier use cases; each checks the caller's access before touching the database. */
@Service
@Transactional
public class SupplierService {

    private final SupplierRepository repository;
    private final SupplierCodes codes;
    private final JdbcClient jdbc;

    SupplierService(SupplierRepository repository, SupplierCodes codes, JdbcClient jdbc) {
        this.repository = repository;
        this.codes = codes;
        this.jdbc = jdbc;
    }

    @Audited(action = "supplier.register", subjectType = "SUPPLIER", subjectId = "#result.id")
    public Supplier register(CurrentUser user, String name, String country, String contactEmail) {
        user.requireAny(OFFICER);
        return repository.save(Supplier.register(codes.next(), name, country, contactEmail));
    }

    @Transactional(readOnly = true)
    public Page<SupplierSummary> list(CurrentUser user, SupplierStatus status, String q, int page, int size) {
        user.requireAny(OFFICER, AUDITOR);
        // Escape LIKE wildcards so q is a literal substring.
        String pattern = q == null || q.isBlank() ? null
                : "%" + q.strip().toLowerCase().replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_") + "%";
        String statusName = status == null ? null : status.name();
        String where = "WHERE (:status::text IS NULL OR status = :status) "
                + "AND (:pattern::text IS NULL OR lower(name) LIKE :pattern)";
        Long total = jdbc.sql("SELECT count(*) FROM supplier " + where)
                .param("status", statusName).param("pattern", pattern).query(Long.class).single();
        var rows = jdbc.sql("SELECT id, name, country, status, trust_score FROM supplier " + where
                        + " ORDER BY id LIMIT :limit OFFSET :offset")
                .param("status", statusName).param("pattern", pattern)
                .param("limit", size).param("offset", (long) page * size)
                .query((rs, n) -> new SupplierSummary(rs.getString("id"), rs.getString("name"),
                        rs.getString("country"), SupplierStatus.valueOf(rs.getString("status")),
                        rs.getInt("trust_score")))
                .list();
        return new PageImpl<>(rows, PageRequest.of(page, size), total);
    }

    @Transactional(readOnly = true)
    public Supplier get(CurrentUser user, String id) {
        user.requireSupplierOrAny(id, OFFICER, AUDITOR);
        return load(id);
    }

    @Audited(action = "supplier.approve", subjectType = "SUPPLIER", subjectId = "#id")
    public Supplier approve(CurrentUser user, String id) {
        user.requireAny(OFFICER);
        var supplier = load(id);
        supplier.approve();
        return repository.save(supplier);
    }

    @Audited(action = "supplier.reject", subjectType = "SUPPLIER", subjectId = "#id")
    public Supplier reject(CurrentUser user, String id, String reason) {
        user.requireAny(OFFICER);
        var supplier = load(id);
        supplier.reject(reason);
        return repository.save(supplier);
    }

    @Audited(action = "supplier.ban", subjectType = "SUPPLIER", subjectId = "#id")
    public Supplier ban(CurrentUser user, String id, String reason) {
        user.requireAny(OFFICER);
        var supplier = load(id);
        supplier.ban(reason, false);
        return repository.save(supplier);
    }

    @Audited(action = "supplier.reinstate", subjectType = "SUPPLIER", subjectId = "#id")
    public Supplier reinstate(CurrentUser user, String id, String reason) {
        user.requireAny(OFFICER);
        var supplier = load(id);
        supplier.reinstate(reason);
        return repository.save(supplier);
    }

    @Audited(action = "supplier.update-profile", subjectType = "SUPPLIER", subjectId = "#id")
    public Supplier updateProfile(CurrentUser user, String id, String name, String contactEmail) {
        user.requireSupplierOrAny(id, OFFICER);
        var supplier = load(id);
        supplier.updateProfile(name, contactEmail);
        return repository.save(supplier);
    }

    @Audited(action = "supplier.add-site", subjectType = "SUPPLIER", subjectId = "#id")
    public Site addSite(CurrentUser user, String id, String name, SiteKind kind, BigDecimal lat, BigDecimal lon) {
        user.requireSupplierOrAny(id, OFFICER);
        var supplier = load(id);
        var site = supplier.addSite(name, kind, lat, lon);
        repository.save(supplier);
        return site;
    }

    @Audited(action = "supplier.update-site", subjectType = "SUPPLIER", subjectId = "#id")
    public Site updateSite(CurrentUser user, String id, UUID siteId, String name, SiteKind kind, BigDecimal lat,
            BigDecimal lon) {
        user.requireSupplierOrAny(id, OFFICER);
        var supplier = load(id);
        supplier.updateSite(siteId, name, kind, lat, lon);
        repository.save(supplier);
        return supplier.getSites().stream().filter(s -> s.getId().equals(siteId)).findFirst().orElseThrow();
    }

    @Audited(action = "supplier.remove-site", subjectType = "SUPPLIER", subjectId = "#id")
    public void removeSite(CurrentUser user, String id, UUID siteId) {
        user.requireSupplierOrAny(id, OFFICER);
        var supplier = load(id);
        supplier.removeSite(siteId);
        repository.save(supplier);
    }

    private Supplier load(String id) {
        return repository.findById(id).orElseThrow(() -> new NotFoundException("Unknown supplier " + id));
    }
}
