package com.ethicalsource.supplier.supplier;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

/** Hands out readable supplier ids (SUP-001) from a Postgres sequence. */
@Component
public class SupplierCodes {

    private final JdbcClient jdbc;

    SupplierCodes(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    public String next() {
        Long n = jdbc.sql("SELECT nextval('supplier_code_seq')").query(Long.class).single();
        return "SUP-%03d".formatted(n);
    }
}
