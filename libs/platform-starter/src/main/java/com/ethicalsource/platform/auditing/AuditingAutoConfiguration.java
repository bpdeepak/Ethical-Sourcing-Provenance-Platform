package com.ethicalsource.platform.auditing;

import org.aspectj.lang.annotation.Aspect;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnClass;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.context.annotation.Bean;
import org.springframework.modulith.events.Externalized;
import org.springframework.transaction.PlatformTransactionManager;

// By name: services without a database do not have the class
@AutoConfiguration(
        afterName = "org.springframework.boot.jdbc.autoconfigure.DataSourceTransactionManagerAutoConfiguration")
@ConditionalOnClass({Aspect.class, PlatformTransactionManager.class, Externalized.class})
public class AuditingAutoConfiguration {

    @Bean
    @ConditionalOnBean(PlatformTransactionManager.class)
    AuditedAspect auditedAspect(PlatformTransactionManager transactions, ApplicationEventPublisher events) {
        return new AuditedAspect(transactions, events);
    }
}
