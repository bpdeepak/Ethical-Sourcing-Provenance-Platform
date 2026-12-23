package com.ethicalsource.gateway;

import static org.springframework.cloud.gateway.server.mvc.filter.BeforeFilterFunctions.uri;
import static org.springframework.cloud.gateway.server.mvc.handler.GatewayRouterFunctions.route;
import static org.springframework.cloud.gateway.server.mvc.handler.HandlerFunctions.http;

import com.ethicalsource.platform.web.PlatformException;
import java.io.UncheckedIOException;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpStatus;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.servlet.function.HandlerFilterFunction;
import org.springframework.web.servlet.function.RouterFunction;
import org.springframework.web.servlet.function.ServerResponse;

@Configuration
@EnableConfigurationProperties(RouteConfig.Routes.class)
class RouteConfig {

    /** Upstream base URLs, one per downstream service; each phase adds its own. */
    @ConfigurationProperties("esp.routes")
    record Routes(String supplierUrl, String provenanceUrl, String complianceUrl, String notificationUrl) {}

    @Bean
    RouterFunction<ServerResponse> supplierRoute(Routes routes) {
        return route("supplier")
                .route(org.springframework.web.servlet.function.RequestPredicates.path("/api/suppliers/**"), http())
                .before(uri(routes.supplierUrl()))
                .filter(upstreamUnavailableAs503())
                .build();
    }

    @Bean
    RouterFunction<ServerResponse> provenanceRoute(Routes routes) {
        return route("provenance")
                .route(org.springframework.web.servlet.function.RequestPredicates.path("/api/provenance/**"), http())
                .before(uri(routes.provenanceUrl()))
                .filter(upstreamUnavailableAs503())
                .build();
    }

    @Bean
    RouterFunction<ServerResponse> complianceRoute(Routes routes) {
        return route("compliance")
                .route(org.springframework.web.servlet.function.RequestPredicates.path("/api/compliance/**"), http())
                .before(uri(routes.complianceUrl()))
                .filter(upstreamUnavailableAs503())
                .build();
    }

    @Bean
    RouterFunction<ServerResponse> notificationRoute(Routes routes) {
        return route("notification")
                .route(org.springframework.web.servlet.function.RequestPredicates.path("/api/notifications/**")
                        .or(org.springframework.web.servlet.function.RequestPredicates.path("/api/actions/**")), http())
                .before(uri(routes.notificationUrl()))
                .filter(upstreamUnavailableAs503())
                .build();
    }

    // The proxy rethrows connect/read failures as IOException wrappers; surface them as a 503 problem.
    private static HandlerFilterFunction<ServerResponse, ServerResponse> upstreamUnavailableAs503() {
        return (request, next) -> {
            try {
                return next.handle(request);
            } catch (ResourceAccessException | UncheckedIOException e) {
                throw new UpstreamUnavailableException();
            }
        };
    }

    static final class UpstreamUnavailableException extends PlatformException {
        UpstreamUnavailableException() {
            super(HttpStatus.SERVICE_UNAVAILABLE, "upstream-unavailable", "The upstream service is unavailable");
        }
    }
}
