package com.ethicalsource.provenance.asset;

import org.springframework.core.convert.converter.Converter;
import org.springframework.data.convert.ReadingConverter;
import org.springframework.data.convert.WritingConverter;

/** Persist units as their lowercase code so raw SQL readers and the spec see `kg`, not `KG`. */
final class MeasureUnitConverters {

    private MeasureUnitConverters() {}

    @WritingConverter
    enum ToCode implements Converter<MeasureUnit, String> {
        INSTANCE;

        @Override
        public String convert(MeasureUnit unit) {
            return unit.code();
        }
    }

    @ReadingConverter
    enum FromCode implements Converter<String, MeasureUnit> {
        INSTANCE;

        @Override
        public MeasureUnit convert(String code) {
            return MeasureUnit.of(code);
        }
    }
}
