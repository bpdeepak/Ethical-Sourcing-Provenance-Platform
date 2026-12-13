package com.ethicalsource.provenance.asset;

import java.util.List;
import org.springframework.context.annotation.Configuration;
import org.springframework.data.jdbc.repository.config.AbstractJdbcConfiguration;

@Configuration(proxyBeanMethods = false)
class AssetJdbcConfig extends AbstractJdbcConfiguration {

    @Override
    protected List<?> userConverters() {
        return List.of(MeasureUnitConverters.ToCode.INSTANCE, MeasureUnitConverters.FromCode.INSTANCE);
    }
}
