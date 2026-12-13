package com.ethicalsource.platform.web;

import com.ethicalsource.platform.security.CurrentUser;
import org.springdoc.core.utils.SpringDocUtils;
import org.springframework.beans.factory.InitializingBean;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnClass;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnWebApplication;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import io.micrometer.tracing.Tracer;

@AutoConfiguration
@ConditionalOnWebApplication(type = ConditionalOnWebApplication.Type.SERVLET)
public class PlatformWebAutoConfiguration {

    @Bean
    @ConditionalOnMissingBean
    PlatformExceptionHandler platformExceptionHandler(ObjectProvider<Tracer> tracer) {
        return new PlatformExceptionHandler(tracer);
    }

    @Configuration(proxyBeanMethods = false)
    @ConditionalOnClass(name = "org.springdoc.core.customizers.OpenApiCustomizer")
    static class OpenApiConfiguration {

        @Bean
        @ConditionalOnMissingBean
        RecordNullability recordNullability() {
            return new RecordNullability();
        }

        /** CurrentUser comes from an argument resolver, so it must not show up as a query param. */
        @Bean
        InitializingBean hideCurrentUserFromOpenApi() {
            return () -> SpringDocUtils.getConfig().addRequestWrapperToIgnore(CurrentUser.class);
        }
    }
}
