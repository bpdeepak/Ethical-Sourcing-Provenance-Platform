package com.ethicalsource.provenance.asset;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.ethicalsource.provenance.common.InvalidRequestException;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class AssetTest {

    private final UUID site = UUID.randomUUID();

    private Asset asset() {
        return Asset.create(UUID.randomUUID(), "cotton", new BigDecimal("10.500"), MeasureUnit.KG, "SUP-A", site,
                Instant.now());
    }

    private Asset shipped() {
        Asset a = asset();
        a.ship("SUP-A", "SUP-B");
        return a;
    }

    private void assertState(Runnable r, String type) {
        assertThatThrownBy(r::run).isInstanceOfSatisfying(AssetStateException.class,
                e -> assertThat(e.errorType()).isEqualTo(type));
    }

    @Test
    void createNormalisesMaterial() {
        assertThat(asset().getMaterial()).isEqualTo("COTTON");
        assertThat(asset().getStatus()).isEqualTo(AssetStatus.ACTIVE);
    }

    @Test
    void createRejectsBadQuantityAndMaterial() {
        for (String q : new String[] {"0", "-1", "1.0001", "1E+16", "1234567890123456"}) {
            assertThatThrownBy(() -> Asset.create(UUID.randomUUID(), "COTTON", new BigDecimal(q), MeasureUnit.KG,
                    "SUP-A", site, Instant.now())).isInstanceOf(InvalidRequestException.class);
        }
        assertThatThrownBy(() -> Asset.create(UUID.randomUUID(), "1x", BigDecimal.ONE, MeasureUnit.KG, "SUP-A",
                site, Instant.now())).isInstanceOf(InvalidRequestException.class);
        assertThatThrownBy(() -> MeasureUnit.of("lbs")).isInstanceOf(InvalidRequestException.class);
    }

    @Test
    void shipMovesToInTransit() {
        Asset a = shipped();
        assertThat(a.getStatus()).isEqualTo(AssetStatus.IN_TRANSIT);
        assertThat(a.getConsignedTo()).isEqualTo("SUP-B");
    }

    @Test
    void shipByNonHolderFails() {
        assertState(() -> asset().ship("SUP-X", "SUP-B"), "not-holder");
    }

    @Test
    void shipToSelfIsBadRequest() {
        assertThatThrownBy(() -> asset().ship("SUP-A", "SUP-A")).isInstanceOf(InvalidRequestException.class);
    }

    @Test
    void shipWhileInTransitFails() {
        assertState(() -> shipped().ship("SUP-A", "SUP-C"), "asset-not-active");
    }

    @Test
    void receiveByConsigneeActivates() {
        Asset a = shipped();
        UUID newSite = UUID.randomUUID();
        a.receive("SUP-B", newSite);
        assertThat(a.getStatus()).isEqualTo(AssetStatus.ACTIVE);
        assertThat(a.getHolderSupplierId()).isEqualTo("SUP-B");
        assertThat(a.getSiteId()).isEqualTo(newSite);
        assertThat(a.getConsignedTo()).isNull();
    }

    @Test
    void receiveByThirdPartyFails() {
        assertState(() -> shipped().receive("SUP-C", site), "not-consignee");
    }

    @Test
    void cancelBySenderReactivates() {
        Asset a = shipped();
        a.cancelShipment("SUP-A");
        assertThat(a.getStatus()).isEqualTo(AssetStatus.ACTIVE);
        assertThat(a.getConsignedTo()).isNull();
    }

    @Test
    void cancelByConsigneeFails() {
        assertState(() -> shipped().cancelShipment("SUP-B"), "not-holder");
    }

    @Test
    void consumeTwiceFails() {
        Asset a = asset();
        a.consume("SUP-A");
        assertState(() -> a.consume("SUP-A"), "asset-not-active");
    }
}
