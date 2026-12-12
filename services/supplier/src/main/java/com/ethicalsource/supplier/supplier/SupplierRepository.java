package com.ethicalsource.supplier.supplier;

import org.springframework.data.repository.ListCrudRepository;
import org.springframework.data.repository.PagingAndSortingRepository;

public interface SupplierRepository
        extends ListCrudRepository<Supplier, String>, PagingAndSortingRepository<Supplier, String> {}
