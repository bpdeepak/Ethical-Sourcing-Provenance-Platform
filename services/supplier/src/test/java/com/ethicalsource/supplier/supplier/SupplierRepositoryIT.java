package com.ethicalsource.supplier.supplier;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.math.BigDecimal;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.data.jdbc.test.autoconfigure.DataJdbcTest;
import org.springframework.boot.jdbc.test.autoconfigure.AutoConfigureTestDatabase;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.context.annotation.Import;
import org.springframework.dao.OptimisticLockingFailureException;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;

@DataJdbcTest
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@Import(SupplierCodes.class)
@Testcontainers
class SupplierRepositoryIT {

    @Container
    @ServiceConnection
    static PostgreSQLContainer postgres = new PostgreSQLContainer("postgres:18-alpine");

    @Autowired SupplierRepository repository;
    @Autowired SupplierCodes codes;

    @Test
    void saveThenLoadRoundTripsWithTwoSites() {
        Supplier s = Supplier.register("SUP-100", "Acme", "IN", "a@acme.example");
        s.addSite("Farm", SiteKind.FARM, new BigDecimal("12.971599"), new BigDecimal("77.594566"));
        s.addSite("Mill", SiteKind.MILL, new BigDecimal("-33.5"), new BigDecimal("-70.25"));

        Supplier saved = repository.save(s);
        assertThat(saved.getVersion()).isNotNull();

        Supplier loaded = repository.findById("SUP-100").orElseThrow();
        assertThat(loaded.getName()).isEqualTo("Acme");
        assertThat(loaded.getCountry()).isEqualTo("IN");
        assertThat(loaded.getStatus()).isEqualTo(SupplierStatus.PENDING);
        assertThat(loaded.getTrustScore()).isEqualTo(70);
        assertThat(loaded.getCreatedAt()).isNotNull();
        assertThat(loaded.getSites()).hasSize(2)
                .extracting(Site::getName).containsExactlyInAnyOrder("Farm", "Mill");
        assertThat(loaded.getSites()).filteredOn(x -> x.getKind() == SiteKind.FARM).singleElement()
                .satisfies(x -> assertThat(x.getLatitude()).isEqualByComparingTo("12.971599"));
    }

    @Test
    void changesToSitesPersist() {
        Supplier s = Supplier.register("SUP-101", "Acme", "IN", "a@acme.example");
        Site keep = s.addSite("Farm", SiteKind.FARM, BigDecimal.ONE, BigDecimal.ONE);
        Site drop = s.addSite("Mill", SiteKind.MILL, BigDecimal.ONE, BigDecimal.ONE);
        s = repository.save(s);

        s.removeSite(drop.getId());
        s.updateSite(keep.getId(), "Farm 2", SiteKind.FARM, BigDecimal.TEN, BigDecimal.TEN);
        repository.save(s);

        Supplier loaded = repository.findById("SUP-101").orElseThrow();
        assertThat(loaded.getSites()).singleElement().satisfies(x -> {
            assertThat(x.getId()).isEqualTo(keep.getId());
            assertThat(x.getName()).isEqualTo("Farm 2");
        });
    }

    @Test
    void codesAreSequentialFromSup001() {
        assertThat(codes.next()).isEqualTo("SUP-001");
        assertThat(codes.next()).isEqualTo("SUP-002");
    }

    @Test
    void concurrentModificationFailsTheSecondSave() {
        repository.save(Supplier.register("SUP-102", "Acme", "IN", "a@acme.example"));
        Supplier first = repository.findById("SUP-102").orElseThrow();
        Supplier second = repository.findById("SUP-102").orElseThrow();

        first.updateProfile("First", "a@acme.example");
        second.updateProfile("Second", "a@acme.example");
        repository.save(first);

        assertThatThrownBy(() -> repository.save(second))
                .isInstanceOf(OptimisticLockingFailureException.class);
    }
}
