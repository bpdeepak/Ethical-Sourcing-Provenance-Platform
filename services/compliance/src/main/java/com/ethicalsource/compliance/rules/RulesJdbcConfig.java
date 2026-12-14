package com.ethicalsource.compliance.rules;

import java.util.List;
import org.springframework.context.annotation.Configuration;
import org.springframework.data.jdbc.repository.config.AbstractJdbcConfiguration;

@Configuration(proxyBeanMethods = false)
class RulesJdbcConfig extends AbstractJdbcConfiguration {

    @Override
    protected List<?> userConverters() {
        return List.of(ParamsJsonConverters.ToJdbc.INSTANCE, ParamsJsonConverters.FromPg.INSTANCE);
    }
}
