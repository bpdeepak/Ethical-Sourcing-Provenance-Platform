package com.ethicalsource.provenance.lineage;

import com.ethicalsource.provenance.common.PgArrays;
import com.ethicalsource.provenance.lineage.LineageGraph.Edge;
import com.ethicalsource.provenance.lineage.LineageGraph.Node;
import java.time.Duration;
import java.time.OffsetDateTime;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;
import org.springframework.dao.QueryTimeoutException;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/**
 * Recursive-CTE walks over lineage_edge. UNION dedupes rows so converging paths cost once; the depth bound (trace)
 * or the asset-only row identity (ancestors) is what ends a cyclic walk, since CYCLE's path column would defeat UNION.
 */
@Component
public class LineageQueries {

    private static final String TRACE_WALK = """
            WITH RECURSIVE walk(asset_id, depth) AS (
                SELECT CAST(:root AS uuid), 0
              UNION
                SELECT e.%s, w.depth + 1
                FROM lineage_edge e JOIN walk w ON e.%s = w.asset_id
                WHERE w.depth < :maxDepth
            )
            SELECT asset_id, depth FROM walk LIMIT :cap""";

    private static final String ANCESTOR_WALK = """
            WITH RECURSIVE walk(asset_id) AS (
                SELECT CAST(:root AS uuid)
              UNION
                SELECT e.parent_asset_id FROM lineage_edge e JOIN walk w ON e.child_asset_id = w.asset_id
            )
            SELECT asset_id FROM walk LIMIT :cap""";

    private final JdbcClient jdbc;
    private final LineageProperties props;

    LineageQueries(JdbcClient jdbc, LineageProperties props) {
        this.jdbc = jdbc;
        this.props = props;
    }

    @Transactional(readOnly = true)
    public LineageGraph trace(UUID root, TraceDirection dir, int maxDepth) {
        return trace(root, dir, maxDepth, props.maxNodes());
    }

    /** The cap is a parameter so tests can exercise it without a special context. */
    @Transactional(readOnly = true)
    public LineageGraph trace(UUID root, TraceDirection dir, int maxDepth, int maxNodes) {
        return guarded(() -> {
            limitStatementTime();
            return traceGraph(root, dir, maxDepth, maxNodes);
        });
    }

    private LineageGraph traceGraph(UUID root, TraceDirection dir, int maxDepth, int maxNodes) {
        Map<UUID, Integer> depths = walk(root, dir, maxDepth, maxNodes);
        String ids = PgArrays.uuids(depths.keySet());
        // The origin event is the CREATE, or the TRANSFORM that output the asset: exactly one row per asset.
        List<Node> nodes = jdbc.sql("""
                SELECT a.id, a.material, a.quantity, a.unit, a.holder_supplier_id, a.status,
                    o.type, o.site_id, o.occurred_at, o.actor_supplier_id
                FROM asset a
                JOIN ledger_event_asset ea ON ea.asset_id = a.id
                JOIN ledger_event o ON o.id = ea.event_id
                    AND ((o.type = 'CREATE' AND ea.role = 'SUBJECT') OR (o.type = 'TRANSFORM' AND ea.role = 'OUTPUT'))
                WHERE a.id IN (SELECT unnest(CAST(:ids AS uuid[])))""")
                .param("ids", ids)
                .query((rs, i) -> {
                    UUID id = rs.getObject("id", UUID.class);
                    return new Node(id, rs.getString("material"), rs.getBigDecimal("quantity"), rs.getString("unit"),
                            rs.getString("holder_supplier_id"), rs.getString("status"), depths.get(id),
                            rs.getString("type"), rs.getObject("site_id", UUID.class),
                            rs.getObject("occurred_at", OffsetDateTime.class).toInstant(),
                            rs.getString("actor_supplier_id"));
                }).list().stream().sorted(Comparator.comparingInt(Node::depth).thenComparing(Node::id)).toList();
        List<Edge> edges = jdbc.sql("""
                SELECT l.parent_asset_id, l.child_asset_id, l.event_id, e.site_id, e.occurred_at
                FROM lineage_edge l JOIN ledger_event e ON e.id = l.event_id
                WHERE l.parent_asset_id IN (SELECT unnest(CAST(:ids AS uuid[])))
                    AND l.child_asset_id IN (SELECT unnest(CAST(:ids AS uuid[])))
                ORDER BY l.parent_asset_id, l.child_asset_id""")
                .param("ids", ids)
                .query((rs, i) -> new Edge(rs.getObject("parent_asset_id", UUID.class),
                        rs.getObject("child_asset_id", UUID.class), rs.getObject("event_id", UUID.class),
                        rs.getObject("site_id", UUID.class),
                        rs.getObject("occurred_at", OffsetDateTime.class).toInstant()))
                .list();
        return new LineageGraph(root, nodes, edges);
    }

    /** Every upstream asset of the root, at any depth. */
    @Transactional(readOnly = true)
    public Set<UUID> ancestors(UUID root) {
        return ancestors(root, props.maxNodes());
    }

    @Transactional(readOnly = true)
    public Set<UUID> ancestors(UUID root, int maxNodes) {
        Set<UUID> all = guarded(() -> {
            limitStatementTime();
            return new java.util.HashSet<>(jdbc.sql(ANCESTOR_WALK).param("root", root)
                    .param("cap", maxNodes + 1).query(UUID.class).list());
        });
        if (all.size() > maxNodes) {
            throw tooLarge(maxNodes);
        }
        return all.stream().filter(id -> !id.equals(root)).collect(Collectors.toSet());
    }

    /** Caps statement time for the rest of the current transaction at the configured budget, never loosening a tighter bound. */
    public void limitStatementTime() {
        limitStatementTime(props.statementTimeout());
    }

    /** Tighten-only variant; public so ITs can force a timeout without a new property. */
    public void limitStatementTime(Duration timeout) {
        jdbc.sql("""
                SELECT set_config('statement_timeout', CAST(CASE WHEN s = 0 OR s > :ms THEN :ms ELSE s END AS text), true)
                FROM (SELECT CAST(extract(epoch FROM CAST(current_setting('statement_timeout') AS interval)) * 1000
                    AS bigint) AS s) cur""")
                .param("ms", timeout.toMillis()).query().singleRow();
    }

    private Map<UUID, Integer> walk(UUID root, TraceDirection dir, int maxDepth, int maxNodes) {
        String sql = dir == TraceDirection.BACK
                ? TRACE_WALK.formatted("parent_asset_id", "child_asset_id")
                : TRACE_WALK.formatted("child_asset_id", "parent_asset_id");
        Map<UUID, Integer> depths = new LinkedHashMap<>();
        // Rows are (asset, depth); one extra row past the cap is enough to know it was exceeded.
        var rows = jdbc.sql(sql).param("root", root).param("maxDepth", maxDepth).param("cap", maxNodes + 1)
                .query((rs, i) -> {
                    depths.merge(rs.getObject("asset_id", UUID.class), rs.getInt("depth"), Math::min);
                    return 1;
                }).list();
        // Hitting the LIMIT means rows were cut off, whatever the distinct count: never return a partial graph.
        if (rows.size() > maxNodes) {
            throw tooLarge(maxNodes);
        }
        return depths;
    }

    private <T> T guarded(java.util.function.Supplier<T> query) {
        try {
            return query.get();
        } catch (QueryTimeoutException e) {
            throw new TraceTimeoutException("Lineage walk exceeded its time budget; retry shortly");
        }
    }

    private static GraphTooLargeException tooLarge(int maxNodes) {
        return new GraphTooLargeException("Lineage graph has more than " + maxNodes + " assets");
    }
}
