package com.ethicalsource.provenance.lineage;

import com.ethicalsource.provenance.lineage.LineageGraph.Edge;
import com.ethicalsource.provenance.lineage.LineageGraph.Node;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

/** Recursive-CTE walks over lineage_edge; CYCLE is cheap insurance, edges are acyclic by construction. */
@Component
public class LineageQueries {

    private static final String WALK = """
            WITH RECURSIVE walk(asset_id, depth) AS (
                SELECT CAST(:root AS uuid), 0
              UNION ALL
                SELECT e.%s, w.depth + 1
                FROM lineage_edge e JOIN walk w ON e.%s = w.asset_id
                WHERE w.depth < :maxDepth
            ) CYCLE asset_id SET is_cycle USING path
            SELECT asset_id, min(depth) AS depth FROM walk WHERE NOT is_cycle GROUP BY asset_id""";

    private final JdbcClient jdbc;

    LineageQueries(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    public LineageGraph trace(UUID root, TraceDirection dir, int maxDepth) {
        Map<UUID, Integer> depths = walk(root, dir, maxDepth);
        List<Node> nodes = jdbc.sql("""
                SELECT id, material, quantity, unit, holder_supplier_id, status FROM asset WHERE id IN (:ids)""")
                .param("ids", depths.keySet())
                .query((rs, i) -> {
                    UUID id = rs.getObject("id", UUID.class);
                    return new Node(id, rs.getString("material"), rs.getBigDecimal("quantity"), rs.getString("unit"),
                            rs.getString("holder_supplier_id"), rs.getString("status"), depths.get(id));
                }).list().stream().sorted(java.util.Comparator.comparingInt(Node::depth).thenComparing(Node::id))
                .toList();
        List<Edge> edges = jdbc.sql("""
                SELECT parent_asset_id, child_asset_id, event_id FROM lineage_edge
                WHERE parent_asset_id IN (:ids) AND child_asset_id IN (:ids)
                ORDER BY parent_asset_id, child_asset_id""")
                .param("ids", depths.keySet())
                .query((rs, i) -> new Edge(rs.getObject("parent_asset_id", UUID.class),
                        rs.getObject("child_asset_id", UUID.class), rs.getObject("event_id", UUID.class)))
                .list();
        return new LineageGraph(root, nodes, edges);
    }

    /** Every upstream asset of the root, at any depth. */
    public Set<UUID> ancestors(UUID root) {
        Set<UUID> all = walk(root, TraceDirection.BACK, Integer.MAX_VALUE).keySet();
        return all.stream().filter(id -> !id.equals(root)).collect(Collectors.toSet());
    }

    private Map<UUID, Integer> walk(UUID root, TraceDirection dir, int maxDepth) {
        String sql = dir == TraceDirection.BACK
                ? WALK.formatted("parent_asset_id", "child_asset_id")
                : WALK.formatted("child_asset_id", "parent_asset_id");
        Map<UUID, Integer> depths = new LinkedHashMap<>();
        jdbc.sql(sql).param("root", root).param("maxDepth", maxDepth)
                .query((rs, i) -> {
                    depths.put(rs.getObject("asset_id", UUID.class), rs.getInt("depth"));
                    return null;
                }).list();
        return depths;
    }
}
