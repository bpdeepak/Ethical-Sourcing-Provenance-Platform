package com.ethicalsource.provenance.lineage;

import java.time.Duration;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;

/** Graph fixtures for tests that need a lineage walk heavy enough to outlast a short statement timeout. */
public final class LineageFixtures {

    public static final int TIMEOUT_LAYERS = 60;
    public static final Duration FORCED_TIMEOUT = Duration.ofMillis(20);
    private static final int WIDTH = 60;

    private LineageFixtures() {}

    /**
     * Layers of WIDTH assets with every asset linked to every asset in the next layer (about 210k edges for 60
     * layers, under the 10k node cap), each with a CREATE origin event as trace needs one per node. Returns an asset
     * in the last layer, whose back walk touches every edge.
     */
    public static UUID denseLayers(JdbcClient jdbc, int layers) {
        UUID ev = UUID.randomUUID();
        UUID seed = UUID.randomUUID();
        UUID site = UUID.randomUUID();
        jdbc.sql("""
                INSERT INTO ledger_event (id, request_id, request_hash, type, actor_supplier_id, actor_user,
                    occurred_at, payload, prev_hashes, hash) VALUES (:id, :id, repeat('a',64), 'CREATE', 'SUP-L1',
                    'u', now(), '{}', ARRAY[]::text[], md5(CAST(:id AS text)) || md5(CAST(:id AS text)))""")
                .param("id", ev).update();
        jdbc.sql("""
                INSERT INTO asset (id, material, quantity, unit, holder_supplier_id, site_id, status, head_hash,
                    created_at) SELECT md5(CAST(:seed AS text) || l || '-' || w)::uuid, 'COTTON', 1, 'kg', 'SUP-L1',
                    CAST(:site AS uuid), 'ACTIVE', repeat('c',64), now()
                FROM generate_series(0, :layers - 1) l, generate_series(0, :width - 1) w""")
                .param("seed", seed).param("site", site).param("layers", layers).param("width", WIDTH).update();
        jdbc.sql("INSERT INTO ledger_event_asset (event_id, asset_id, role) SELECT :ev, id, 'SUBJECT' FROM asset WHERE site_id = :site")
                .param("ev", ev).param("site", site).update();
        jdbc.sql("""
                INSERT INTO lineage_edge (parent_asset_id, child_asset_id, event_id)
                SELECT md5(CAST(:seed AS text) || (l - 1) || '-' || p)::uuid, md5(CAST(:seed AS text) || l || '-' || c)::uuid, :ev
                FROM generate_series(1, :layers - 1) l, generate_series(0, :width - 1) p, generate_series(0, :width - 1) c""")
                .param("seed", seed).param("ev", ev).param("layers", layers).param("width", WIDTH).update();
        return jdbc.sql("SELECT md5(CAST(:seed AS text) || :last || '-0')::uuid").param("seed", seed)
                .param("last", layers - 1).query(UUID.class).single();
    }
}
