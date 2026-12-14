package com.ethicalsource.compliance.directory;

import java.net.URI;
import java.net.http.HttpClient;
import java.util.Map;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.http.converter.FormHttpMessageConverter;
import org.springframework.security.authentication.AnonymousAuthenticationToken;
import org.springframework.security.core.authority.AuthorityUtils;
import org.springframework.security.oauth2.client.AuthorizedClientServiceOAuth2AuthorizedClientManager;
import org.springframework.security.oauth2.client.OAuth2AuthorizedClientManager;
import org.springframework.security.oauth2.client.OAuth2AuthorizedClientProviderBuilder;
import org.springframework.security.oauth2.client.OAuth2AuthorizedClientService;
import org.springframework.security.oauth2.client.endpoint.OAuth2AccessTokenResponseClient;
import org.springframework.security.oauth2.client.endpoint.OAuth2ClientCredentialsGrantRequest;
import org.springframework.security.oauth2.client.endpoint.RestClientClientCredentialsTokenResponseClient;
import org.springframework.security.oauth2.client.http.OAuth2ErrorResponseErrorHandler;
import org.springframework.security.oauth2.client.registration.ClientRegistrationRepository;
import org.springframework.security.oauth2.client.web.client.OAuth2ClientHttpRequestInterceptor;
import org.springframework.security.oauth2.core.http.converter.OAuth2AccessTokenResponseHttpMessageConverter;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.support.RestClientAdapter;
import org.springframework.web.service.invoker.HttpServiceProxyFactory;
import org.springframework.web.util.DefaultUriBuilderFactory;
import org.springframework.web.util.UriBuilder;
import org.springframework.web.util.UriBuilderFactory;

@Configuration(proxyBeanMethods = false)
@EnableConfigurationProperties(KeycloakProperties.class)
class DirectoryConfig {

    static final String REGISTRATION_ID = "esp-compliance";

    // Service-style manager: audit scheduling runs on request threads without a user session to hold the token.
    @Bean
    OAuth2AuthorizedClientManager directoryAuthorizedClientManager(ClientRegistrationRepository registrations,
            OAuth2AuthorizedClientService clients, KeycloakProperties props) {
        var manager = new AuthorizedClientServiceOAuth2AuthorizedClientManager(registrations, clients);
        manager.setAuthorizedClientProvider(OAuth2AuthorizedClientProviderBuilder.builder()
                .clientCredentials(c -> c.accessTokenResponseClient(tokenClient(props))).build());
        return manager;
    }

    // The default token client has no timeouts, so a hung Keycloak would hang the request.
    private static OAuth2AccessTokenResponseClient<OAuth2ClientCredentialsGrantRequest> tokenClient(
            KeycloakProperties props) {
        var errorHandler = new OAuth2ErrorResponseErrorHandler();
        var tokenRestClient = RestClient.builder().requestFactory(requestFactory(props))
                .configureMessageConverters(converters -> converters
                        .addCustomConverter(new FormHttpMessageConverter())
                        .addCustomConverter(new OAuth2AccessTokenResponseHttpMessageConverter()))
                .defaultStatusHandler(HttpStatusCode::isError,
                        (request, response) -> errorHandler.handleError(request.getURI(), request.getMethod(), response))
                .build();
        var client = new RestClientClientCredentialsTokenResponseClient();
        client.setRestClient(tokenRestClient);
        return client;
    }

    private static JdkClientHttpRequestFactory requestFactory(KeycloakProperties props) {
        var factory = new JdkClientHttpRequestFactory(
                HttpClient.newBuilder().connectTimeout(props.connectTimeout()).build());
        factory.setReadTimeout(props.readTimeout());
        return factory;
    }

    @Bean
    KeycloakAdminClient keycloakAdminClient(KeycloakProperties props, KeycloakAdminEndpoint endpoint,
            OAuth2AuthorizedClientManager directoryAuthorizedClientManager) {
        var interceptor = new OAuth2ClientHttpRequestInterceptor(directoryAuthorizedClientManager);
        interceptor.setClientRegistrationIdResolver(request -> REGISTRATION_ID);
        // One fixed principal so the service token is cached once, not per calling user.
        interceptor.setPrincipalResolver(request -> new AnonymousAuthenticationToken(REGISTRATION_ID,
                REGISTRATION_ID, AuthorityUtils.createAuthorityList("ROLE_ANONYMOUS")));

        RestClient restClient = RestClient.builder().uriBuilderFactory(new PerCallBaseUrl(endpoint))
                .requestFactory(requestFactory(props)).requestInterceptor(interceptor).build();
        return HttpServiceProxyFactory.builderFor(RestClientAdapter.create(restClient)).build()
                .createClient(KeycloakAdminClient.class);
    }

    /** Resolves the base URL from the endpoint holder on every request. */
    private record PerCallBaseUrl(KeycloakAdminEndpoint endpoint) implements UriBuilderFactory {

        @Override
        public URI expand(String uriTemplate, Map<String, ?> uriVars) {
            return current().expand(uriTemplate, uriVars);
        }

        @Override
        public URI expand(String uriTemplate, Object... uriVars) {
            return current().expand(uriTemplate, uriVars);
        }

        @Override
        public UriBuilder uriString(String uriTemplate) {
            return current().uriString(uriTemplate);
        }

        @Override
        public UriBuilder builder() {
            return current().builder();
        }

        private DefaultUriBuilderFactory current() {
            return new DefaultUriBuilderFactory(endpoint.url());
        }
    }
}
