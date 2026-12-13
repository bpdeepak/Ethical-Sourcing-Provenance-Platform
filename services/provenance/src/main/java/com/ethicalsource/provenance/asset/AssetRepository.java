package com.ethicalsource.provenance.asset;

import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jdbc.repository.query.Query;
import org.springframework.data.repository.CrudRepository;
import org.springframework.data.repository.query.Param;

public interface AssetRepository extends CrudRepository<Asset, UUID> {

    @Query("SELECT * FROM asset WHERE id = :id FOR UPDATE")
    Optional<Asset> lockById(@Param("id") UUID id);
}
