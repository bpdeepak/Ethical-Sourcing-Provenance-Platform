package com.ethicalsource.provenance.asset;

import com.ethicalsource.platform.security.CurrentUser;
import com.ethicalsource.platform.security.Role;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

/** Officers see everything; a supplier sees assets it holds, is consigned, or has acted on. */
@Component
public class AssetVisibility {

    private final JdbcClient jdbc;

    AssetVisibility(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    public boolean canSee(CurrentUser user, UUID assetId) {
        if (user.has(Role.OFFICER)) {
            return true;
        }
        if (!user.has(Role.SUPPLIER) || user.supplierId() == null) {
            return false;
        }
        return jdbc.sql("""
                SELECT EXISTS (
                    SELECT 1 FROM asset a
                    WHERE a.id = :id AND (a.holder_supplier_id = :s OR a.consigned_to = :s)
                  UNION ALL
                    SELECT 1 FROM ledger_event_asset ea JOIN ledger_event e ON e.id = ea.event_id
                    WHERE ea.asset_id = :id AND e.actor_supplier_id = :s)""")
                .param("id", assetId).param("s", user.supplierId()).query(Boolean.class).single();
    }
}
