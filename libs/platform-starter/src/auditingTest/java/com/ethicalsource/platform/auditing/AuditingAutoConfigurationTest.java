package com.ethicalsource.platform.auditing;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;

import org.aspectj.lang.annotation.Aspect;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.test.context.FilteredClassLoader;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.modulith.events.Externalized;
import org.springframework.transaction.PlatformTransactionManager;

class AuditingAutoConfigurationTest {

    private final ApplicationContextRunner withoutDatabase = new ApplicationContextRunner()
            .withConfiguration(AutoConfigurations.of(AuditingAutoConfiguration.class));
    private final ApplicationContextRunner complete = withoutDatabase
            .withBean(PlatformTransactionManager.class, () -> mock(PlatformTransactionManager.class));

    @Test
    void isActiveWhenEverythingIsPresent() {
        complete.run(context -> assertThat(context).hasSingleBean(AuditedAspect.class));
    }

    @Test
    void backsOffWithoutATransactionManager() {
        withoutDatabase.run(context -> assertThat(context).hasNotFailed().doesNotHaveBean(AuditedAspect.class));
    }

    @ParameterizedTest
    @ValueSource(classes = {Aspect.class, PlatformTransactionManager.class, Externalized.class})
    void backsOffWhenALibraryIsMissing(Class<?> missing) {
        complete.withClassLoader(new FilteredClassLoader(missing))
                .run(context -> assertThat(context).hasNotFailed().doesNotHaveBean(AuditedAspect.class));
    }
}
