package com.ethicalsource.compliance.rules;

import java.sql.JDBCType;
import org.postgresql.util.PGobject;
import org.springframework.core.convert.converter.Converter;
import org.springframework.data.convert.ReadingConverter;
import org.springframework.data.convert.WritingConverter;
import org.springframework.data.jdbc.core.mapping.JdbcValue;

/** Postgres rejects text for a jsonb column, so write as OTHER and read the driver's PGobject. */
final class ParamsJsonConverters {

    private ParamsJsonConverters() {}

    @WritingConverter
    enum ToJdbc implements Converter<ParamsJson, JdbcValue> {
        INSTANCE;

        @Override
        public JdbcValue convert(ParamsJson params) {
            return JdbcValue.of(params.json(), JDBCType.OTHER);
        }
    }

    @ReadingConverter
    enum FromPg implements Converter<PGobject, ParamsJson> {
        INSTANCE;

        @Override
        public ParamsJson convert(PGobject value) {
            return new ParamsJson(value.getValue());
        }
    }
}
