package com.ethicalsource.provenance.asset;

import static org.assertj.core.api.Assertions.assertThat;

import com.ethicalsource.provenance.ProvenanceIT;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.transaction.support.TransactionTemplate;

class AssetRepositoryIT extends ProvenanceIT {

    @Autowired AssetRepository assets;
    @Autowired JdbcClient jdbc;
    @Autowired TransactionTemplate tx;

    @Test
    void roundTripsEveryFieldAndStoresUnitCode() {
        UUID id = UUID.randomUUID();
        UUID site = UUID.randomUUID();
        Instant now = Instant.now().truncatedTo(ChronoUnit.MICROS);
        Asset a = Asset.create(id, "cotton", new BigDecimal("12.500"), MeasureUnit.M2, "SUP-A", site, now);
        a.advanceHead("f".repeat(64));
        assets.save(a);

        assertThat(jdbc.sql("SELECT unit FROM asset WHERE id = :id").param("id", id).query(String.class).single())
                .isEqualTo("m2");

        Asset loaded = tx.execute(s -> assets.lockById(id).orElseThrow());
        assertThat(loaded.getId()).isEqualTo(id);
        assertThat(loaded.getMaterial()).isEqualTo("COTTON");
        assertThat(loaded.getQuantity()).isEqualByComparingTo("12.5").extracting(BigDecimal::scale).isEqualTo(3);
        assertThat(loaded.getUnit()).isEqualTo(MeasureUnit.M2);
        assertThat(loaded.getHolderSupplierId()).isEqualTo("SUP-A");
        assertThat(loaded.getSiteId()).isEqualTo(site);
        assertThat(loaded.getStatus()).isEqualTo(AssetStatus.ACTIVE);
        assertThat(loaded.getConsignedTo()).isNull();
        assertThat(loaded.getHeadHash()).isEqualTo("f".repeat(64));
        assertThat(loaded.getCreatedAt()).isEqualTo(now);
        long v0 = loaded.getVersion();

        loaded.ship("SUP-A", "SUP-B");
        assets.save(loaded);
        Asset shipped = tx.execute(s -> assets.lockById(id).orElseThrow());
        assertThat(shipped.getVersion()).isEqualTo(v0 + 1);
        assertThat(shipped.getStatus()).isEqualTo(AssetStatus.IN_TRANSIT);
        assertThat(shipped.getConsignedTo()).isEqualTo("SUP-B");
    }
}
