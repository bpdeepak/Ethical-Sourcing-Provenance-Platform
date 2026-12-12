package com.ethicalsource.platform.config;

import java.io.IOException;
import java.io.UncheckedIOException;
import org.springframework.boot.EnvironmentPostProcessor;
import org.springframework.boot.SpringApplication;
import org.springframework.core.env.ConfigurableEnvironment;
import org.springframework.core.env.PropertiesPropertySource;
import org.springframework.core.io.ClassPathResource;
import org.springframework.core.io.support.PropertiesLoaderUtils;
import org.springframework.util.ClassUtils;

/** Adds platform defaults at lowest precedence so any service or env setting wins. */
public class PlatformDefaultsEnvironmentPostProcessor implements EnvironmentPostProcessor {

    static final String SOURCE_NAME = "espPlatformDefaults";
    private static final String READINESS_INCLUDE = "management.endpoint.health.group.readiness.include";

    @Override
    public void postProcessEnvironment(ConfigurableEnvironment environment, SpringApplication application) {
        try {
            var props = PropertiesLoaderUtils.loadProperties(new ClassPathResource("esp-platform-defaults.properties"));
            // Only services that ship JDBC have a db health contributor to gate readiness on.
            if (ClassUtils.isPresent("org.springframework.jdbc.core.JdbcTemplate", getClass().getClassLoader())) {
                props.setProperty(READINESS_INCLUDE, "readinessState,db");
            }
            environment.getPropertySources().addLast(new PropertiesPropertySource(SOURCE_NAME, props));
        } catch (IOException e) {
            throw new UncheckedIOException("Cannot load esp-platform-defaults.properties", e);
        }
    }
}
