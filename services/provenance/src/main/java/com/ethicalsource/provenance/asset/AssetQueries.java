package com.ethicalsource.provenance.asset;

import com.ethicalsource.platform.security.CurrentUser;
import com.ethicalsource.platform.security.Role;
import com.ethicalsource.platform.web.ForbiddenException;
import com.ethicalsource.platform.web.NotFoundException;
import com.ethicalsource.provenance.common.InvalidRequestException;
import com.ethicalsource.provenance.ledger.AssetRole;
import com.ethicalsource.provenance.ledger.LedgerType;
import com.ethicalsource.provenance.lineage.LineageGraph;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.OptionalLong;
import java.util.UUID;
import org.jspecify.annotations.Nullable;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;

/** Read side of assets: detail with history, and scoped listing. */
@Service
public class AssetQueries {

    public static final int DEFAULT_PAGE_SIZE = 20;
    public static final int MAX_PAGE_SIZE = 100;

    public record AssetSummary(UUID id, String material, BigDecimal quantity, String unit,
            @Nullable String holderSupplierId,
            @Nullable UUID siteId, AssetStatus status, @Nullable String consignedTo, @Nullable String headHash,
            Instant createdAt) {}

    public record EventView(UUID eventId, LedgerType type, String actorSupplierId, @Nullable UUID siteId,
            Instant occurredAt, String hash, List<String> prevHashes, AssetRole role) {}

    public record AssetDetail(AssetSummary asset, List<EventView> events) {}

    public record AssetPage(List<AssetSummary> content, int page, int size, long total) {}

    private final JdbcClient jdbc;
    private final AssetVisibility visibility;

    AssetQueries(JdbcClient jdbc, AssetVisibility visibility) {
        this.jdbc = jdbc;
        this.visibility = visibility;
    }

    /** Roles and visibility for one asset: auditors 403, unseen or missing assets 404. */
    public void requireVisible(CurrentUser user, UUID assetId) {
        requireReader(user);
        boolean exists = jdbc.sql("SELECT EXISTS (SELECT 1 FROM asset WHERE id = :id)").param("id", assetId)
                .query(Boolean.class).single();
        if (!exists || !visibility.canSee(user, assetId)) {
            throw new NotFoundException("Asset " + assetId + " not found");
        }
    }

    /** Former holders see only history up to their own last event, and no custody beyond themselves. */
    public AssetDetail get(CurrentUser user, UUID assetId) {
        requireVisible(user, assetId);
        AssetSummary asset = jdbc.sql(SELECT_ASSET + " WHERE id = :id").param("id", assetId)
                .query(AssetQueries::summary).single();
        record Row(long seq, EventView view) {}
        List<Row> rows = jdbc.sql("""
                SELECT e.seq, e.id, e.type, e.actor_supplier_id, e.site_id, e.occurred_at, e.hash, e.prev_hashes,
                    ea.role
                FROM ledger_event e JOIN ledger_event_asset ea ON ea.event_id = e.id
                WHERE ea.asset_id = :id ORDER BY e.seq DESC""").param("id", assetId)
                .query((rs, i) -> new Row(rs.getLong("seq"), new EventView(rs.getObject("id", UUID.class),
                        LedgerType.valueOf(rs.getString("type")), rs.getString("actor_supplier_id"),
                        rs.getObject("site_id", UUID.class),
                        rs.getObject("occurred_at", OffsetDateTime.class).toInstant(), rs.getString("hash").strip(),
                        List.of((String[]) rs.getArray("prev_hashes").getArray()),
                        AssetRole.valueOf(rs.getString("role")))))
                .list();
        String self = user.supplierId();
        if (seesCustody(user, asset.holderSupplierId(), asset.consignedTo())) {
            return new AssetDetail(asset, rows.stream().map(Row::view).toList());
        }
        long cutoff = rows.stream().filter(r -> self.equals(r.view().actorSupplierId())).mapToLong(Row::seq)
                .max().orElse(Long.MIN_VALUE);
        var redacted = new AssetSummary(asset.id(), asset.material(), asset.quantity(), asset.unit(), null,
                null, asset.status(), null, null, asset.createdAt());
        return new AssetDetail(redacted, rows.stream().filter(r -> r.seq() <= cutoff).map(Row::view).toList());
    }

    /** A former holder must not learn the current holder through the root of a trace. */
    public LineageGraph redactRoot(CurrentUser user, LineageGraph graph) {
        var custody = jdbc.sql("SELECT holder_supplier_id, consigned_to FROM asset WHERE id = :id")
                .param("id", graph.root())
                .query((rs, i) -> new String[] {rs.getString(1), rs.getString(2)}).single();
        if (seesCustody(user, custody[0], custody[1])) {
            return graph;
        }
        var nodes = graph.nodes().stream().map(n -> n.id().equals(graph.root())
                ? new LineageGraph.Node(n.id(), n.material(), n.quantity(), n.unit(), null, n.status(), n.depth(),
                        n.originType(), n.originSiteId(), n.originAt(), n.originActorSupplierId())
                : n).toList();
        return new LineageGraph(graph.root(), nodes, graph.edges());
    }

    /** Whether the caller may see the asset's current custody: officer, holder or consignee. */
    public boolean seesCustody(CurrentUser user, UUID assetId) {
        var custody = jdbc.sql("SELECT holder_supplier_id, consigned_to FROM asset WHERE id = :id")
                .param("id", assetId).query((rs, i) -> new String[] {rs.getString(1), rs.getString(2)}).single();
        return seesCustody(user, custody[0], custody[1]);
    }

    /** The last event seq a former holder may see on the asset; empty when the caller sees all of it. */
    public OptionalLong historyCutoff(CurrentUser user, UUID assetId) {
        if (seesCustody(user, assetId)) {
            return OptionalLong.empty();
        }
        return OptionalLong.of(jdbc.sql("""
                SELECT COALESCE(MAX(e.seq), -1) FROM ledger_event e JOIN ledger_event_asset ea ON ea.event_id = e.id
                WHERE ea.asset_id = :id AND e.actor_supplier_id = :self""")
                .param("id", assetId).param("self", user.supplierId()).query(Long.class).single());
    }

    private static boolean seesCustody(CurrentUser user, @Nullable String holder, @Nullable String consignee) {
        String self = user.supplierId();
        return user.has(Role.OFFICER) || (self != null && (self.equals(holder) || self.equals(consignee)));
    }

    public AssetPage list(CurrentUser user, @Nullable String holder, @Nullable String status,
            @Nullable String material, @Nullable String madeBy, int page, int size) {
        requireReader(user);
        if (page < 0 || size < 1 || size > MAX_PAGE_SIZE) {
            throw new InvalidRequestException("page must be >= 0 and size between 1 and " + MAX_PAGE_SIZE);
        }
        boolean officer = user.has(Role.OFFICER);
        String effectiveHolder = officer ? holder : supplierOf(user);
        var where = new ArrayList<String>();
        var params = new java.util.LinkedHashMap<String, Object>();
        if (effectiveHolder != null && !effectiveHolder.isBlank()) {
            // Suppliers also see shipments consigned to them, since they can receive them.
            where.add(officer ? "holder_supplier_id = :holder"
                    : "(holder_supplier_id = :holder OR consigned_to = :holder)");
            params.put("holder", effectiveHolder);
        }
        if (status != null && !status.isBlank()) {
            where.add("status = :status");
            params.put("status", parseStatus(status).name());
        }
        if (material != null && !material.isBlank()) {
            where.add("material = :material");
            params.put("material", Material.normalise(material));
        }
        // Unlike holder, this still finds goods the supplier has since passed on.
        if (officer && madeBy != null && !madeBy.isBlank()) {
            where.add("""
                    id IN (SELECT ea.asset_id FROM ledger_event e JOIN ledger_event_asset ea ON ea.event_id = e.id
                        WHERE e.actor_supplier_id = :madeBy
                        AND (e.type = 'CREATE' OR (e.type = 'TRANSFORM' AND ea.role = 'OUTPUT')))""");
            params.put("madeBy", madeBy);
        }
        String clause = where.isEmpty() ? "" : " WHERE " + String.join(" AND ", where);
        long total = bind(jdbc.sql("SELECT count(*) FROM asset" + clause), params).query(Long.class).single();
        List<AssetSummary> content = bind(jdbc.sql(SELECT_ASSET + clause
                + " ORDER BY created_at DESC, id LIMIT :limit OFFSET :offset"), params)
                .param("limit", size).param("offset", (long) page * size).query(AssetQueries::summary).list();
        return new AssetPage(content, page, size, total);
    }

    private static final String SELECT_ASSET = """
            SELECT id, material, quantity, unit, holder_supplier_id, site_id, status, consigned_to, head_hash,
                created_at FROM asset""";

    private static JdbcClient.StatementSpec bind(JdbcClient.StatementSpec spec, java.util.Map<String, Object> params) {
        return spec.params(params);
    }

    private static AssetSummary summary(java.sql.ResultSet rs, int i) throws java.sql.SQLException {
        return new AssetSummary(rs.getObject("id", UUID.class), rs.getString("material"),
                rs.getBigDecimal("quantity"), rs.getString("unit"), rs.getString("holder_supplier_id"),
                rs.getObject("site_id", UUID.class), AssetStatus.valueOf(rs.getString("status")),
                rs.getString("consigned_to"), rs.getString("head_hash").strip(),
                rs.getObject("created_at", OffsetDateTime.class).toInstant());
    }

    private static AssetStatus parseStatus(String status) {
        try {
            return AssetStatus.valueOf(status.toUpperCase(java.util.Locale.ROOT));
        } catch (IllegalArgumentException e) {
            throw new InvalidRequestException("Unknown status: " + status);
        }
    }

    private static String supplierOf(CurrentUser user) {
        if (user.supplierId() == null) {
            throw new ForbiddenException("Token carries no supplier_id");
        }
        return user.supplierId();
    }

    private static void requireReader(CurrentUser user) {
        user.requireAny(Role.OFFICER, Role.SUPPLIER);
    }
}
