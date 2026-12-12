package com.ethicalsource.platform.config;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.springframework.boot.SpringApplication;
import org.springframework.mock.env.MockEnvironment;

class PlatformDefaultsEnvironmentPostProcessorTest {

    private final PlatformDefaultsEnvironmentPostProcessor processor = new PlatformDefaultsEnvironmentPostProcessor();

    private MockEnvironment run(MockEnvironment env) {
        processor.postProcessEnvironment(env, new SpringApplication());
        return env;
    }

    @Test
    void defaultsAreAppliedWhenNotSet() {
        var env = run(new MockEnvironment());
        assertThat(env.getProperty("spring.threads.virtual.enabled")).isEqualTo("true");
        assertThat(env.getProperty("management.tracing.sampling.probability")).isEqualTo("1.0");
        assertThat(env.getProperty("server.shutdown")).isEqualTo("graceful");
        assertThat(env.getProperty("management.endpoint.health.probes.enabled")).isEqualTo("true");
        assertThat(env.getProperty("spring.jpa.open-in-view")).isEqualTo("false");
        assertThat(env.getProperty("spring.jpa.hibernate.ddl-auto")).isEqualTo("none");
        assertThat(env.getProperty("logging.structured.format.console")).isEqualTo("ecs");
        assertThat(env.getProperty("management.opentelemetry.tracing.export.otlp.endpoint"))
                .isEqualTo("http://otel-lgtm:4318/v1/traces");
        assertThat(env.getProperty("management.otlp.metrics.export.url"))
                .isEqualTo("http://otel-lgtm:4318/v1/metrics");
        assertThat(env.getProperty("management.opentelemetry.logging.export.otlp.endpoint"))
                .isEqualTo("http://otel-lgtm:4318/v1/logs");
        assertThat(env.getProperty("management.tracing.export.enabled")).isEqualTo("true");
    }

    @Test
    void explicitPropertyOverridesDefault() {
        var env = new MockEnvironment().withProperty("server.shutdown", "immediate");
        assertThat(run(env).getProperty("server.shutdown")).isEqualTo("immediate");
    }

    @Test
    void otlpEndpointFollowsStandardEnvVar() {
        var env = new MockEnvironment().withProperty("OTEL_EXPORTER_OTLP_ENDPOINT", "http://collector:4318");
        assertThat(run(env).getProperty("management.opentelemetry.tracing.export.otlp.endpoint"))
                .isEqualTo("http://collector:4318/v1/traces");
    }

    @Test
    void espOtelDisabledSwitchesEveryExportOff() {
        var env = run(new MockEnvironment().withProperty("ESP_OTEL_ENABLED", "false"));
        assertThat(env.getProperty("management.tracing.export.enabled")).isEqualTo("false");
        assertThat(env.getProperty("management.tracing.export.otlp.enabled")).isEqualTo("false");
        assertThat(env.getProperty("management.otlp.metrics.export.enabled")).isEqualTo("false");
        assertThat(env.getProperty("management.logging.export.enabled")).isEqualTo("false");
        assertThat(env.getProperty("management.logging.export.otlp.enabled")).isEqualTo("false");
    }

    @Test
    void readinessGroupOmitsDbWithoutJdbcOnClasspath() {
        var env = run(new MockEnvironment());
        assertThat(env.getProperty("management.endpoint.health.group.readiness.include"))
                .isEqualTo("readinessState");
    }
}
