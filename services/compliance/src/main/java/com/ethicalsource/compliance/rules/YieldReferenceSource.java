package com.ethicalsource.compliance.rules;

import java.util.List;
import java.util.function.Supplier;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

/** Reads the yield reference table; it is small and rarely changed, so each call reads it fresh. */
@Component
public class YieldReferenceSource implements Supplier<YieldReferences> {

    private final JdbcClient jdbc;

    YieldReferenceSource(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    public List<YieldReference> rows() {
        return jdbc.sql("""
                SELECT input_material, output_material, input_unit, output_unit, min_yield, max_yield
                FROM yield_reference ORDER BY input_material, output_material, input_unit, output_unit""")
                .query((rs, n) -> new YieldReference(rs.getString("input_material"), rs.getString("output_material"),
                        rs.getString("input_unit"), rs.getString("output_unit"), rs.getBigDecimal("min_yield"),
                        rs.getBigDecimal("max_yield")))
                .list();
    }

    @Override
    public YieldReferences get() {
        return YieldReferences.of(rows());
    }
}
