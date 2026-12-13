# 0016. Lineage as recursive CTEs in PostgreSQL

Date: 2026-12-13
Status: accepted

## Context

"What went into this garment" and "what was this cotton lot used for" are graph walks over TRANSFORM edges
(`lineage_edge(parent, child, event)`). The platform already runs PostgreSQL, and the graphs are narrow and
shallow (a supply chain has a handful of stages).

## Decision

Walk the graph with a recursive CTE through `JdbcClient` ([ADR 0011](0011-spring-data-jdbc.md) allows it for
non-aggregate queries). Indexes on both `lineage_edge` columns make each hop an index lookup.

- **`UNION`, not `UNION ALL`.** The CTE carries `(asset_id, depth)` and `UNION` drops duplicates. The first
  plan used `UNION ALL` with a `CYCLE` clause and exploded: on a 48-layer lattice with two parents per node it
  did not finish in 15 s, because the number of paths is exponential while the number of nodes is small. With
  `UNION` the same query took 7.4 ms for 1176 rows. `ancestors()` (used by verify) dedupes on `asset_id`.
- **No `CYCLE` clause.** Cycles cannot be created (edges come only from TRANSFORM, whose outputs are new
  assets), and `UNION` plus the depth bound terminate a cycle anyway. Dropping the clause also removed the
  path column.
- **Bounds that fail closed.** `maxDepth` defaults to 50 and is capped at 200. `esp.lineage.max-nodes`
  (10000) limits the walk with `LIMIT cap+1`; reaching it returns 422 `graph-too-large`, never a silently
  truncated graph. `SET LOCAL statement_timeout` (5 s) runs inside the read-only transaction; a timeout maps to
  503 `trace-timeout` with `Retry-After: 5`, while the node cap stays 422.
- **Id sets as one array.** Follow-up queries bind ids as a single `uuid[]` with
  `IN (SELECT unnest(CAST(:ids AS uuid[])))`. `= ANY(:ids)` re-scanned the array per row and timed out at 40k
  ids; a long `IN (...)` list hits bind-parameter limits.
- **Visibility.** Officers see everything. Suppliers see assets they hold, held or are consigned. The forward
  trace is officer only (it reveals who used the material). A former holder sees events only up to their own
  last event, with holder, consignee, site and `headHash` set to null, and the trace root's holder is nulled
  too. Anything not visible is 404, not 403, so existence is not leaked.

Evidence: [`assets/0016-trace-explain.txt`](assets/0016-trace-explain.txt) holds `EXPLAIN (ANALYZE, BUFFERS)`
for the lattice above (7.4 ms, 3974 buffer hits, `lineage_edge_child_idx`, 1176 index searches) and an earlier
capture on a 5001-node tree (about 31 ms worst case).

**2b gap, supplier list index.** The supplier asset list filters `holder_supplier_id = :h OR consigned_to = :h`.
On 50k assets over 500 suppliers (Postgres, after `ANALYZE`) the plan is `Bitmap Heap Scan` over a `BitmapOr` of
`asset_holder_idx` and `asset_consigned_to_idx`, then a top-N sort: 0.26 ms, 104 buffer hits for the page and
0.20 ms for the count. No new migration is needed.

## Alternatives

- **Neo4j:** natural traversal syntax, but a second database to run, back up and secure, and a second place
  to keep consistent with the ledger. The queries here are bounded walks, not graph analytics.
- **Apache AGE (graph on Postgres):** one database, but an extension that is not in the CloudNativePG image
  and trails Postgres releases. It would block upgrades of the platform's own Postgres.
- **Materialised closure table:** fast reads, but every TRANSFORM must update it and it can drift from the
  ledger.

## Consequences

- Good: one database and one transaction boundary. Lineage and ledger cannot disagree.
- Good: the plan was measured and corrected, not assumed.
- Bad: very wide or deep graphs are refused (422) rather than served; raise the cap deliberately.
- Bad: a timed-out walk answers 503 and a retry may time out again; the cause is a graph too heavy for the budget.
- Watch: recursive CTE cost scales with edges visited. Re-run the EXPLAIN if the graph shape changes.
