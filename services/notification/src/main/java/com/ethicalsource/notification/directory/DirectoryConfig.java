package com.ethicalsource.notification.directory;

import java.net.http.HttpClient;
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

@Configuration(proxyBeanMethods = false)
@EnableConfigurationProperties(KeycloakProperties.class)
class DirectoryConfig {

    static final String REGISTRATION_ID = "esp-notification";

    // Service-style manager: the email worker has no user session to hold the token.
    @Bean
    OAuth2AuthorizedClientManager directoryAuthorizedClientManager(ClientRegistrationRepository registrations,
            OAuth2AuthorizedClientService clients, KeycloakProperties props) {
        var manager = new AuthorizedClientServiceOAuth2AuthorizedClientManager(registrations, clients);
        manager.setAuthorizedClientProvider(OAuth2AuthorizedClientProviderBuilder.builder()
                .clientCredentials(c -> c.accessTokenResponseClient(tokenClient(props))).build());
        return manager;
    }

    // The default token client has no timeouts, so a hung Keycloak would hang the worker.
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
    KeycloakUsersClient keycloakUsersClient(KeycloakProperties props,
            OAuth2AuthorizedClientManager directoryAuthorizedClientManager) {
        var interceptor = new OAuth2ClientHttpRequestInterceptor(directoryAuthorizedClientManager);
        interceptor.setClientRegistrationIdResolver(request -> REGISTRATION_ID);
        // One fixed principal, so the service token is cached once
        interceptor.setPrincipalResolver(request -> new AnonymousAuthenticationToken(REGISTRATION_ID,
                REGISTRATION_ID, AuthorityUtils.createAuthorityList("ROLE_ANONYMOUS")));

        RestClient restClient = RestClient.builder().baseUrl(props.adminUrl())
                .requestFactory(requestFactory(props)).requestInterceptor(interceptor).build();
        return HttpServiceProxyFactory.builderFor(RestClientAdapter.create(restClient)).build()
                .createClient(KeycloakUsersClient.class);
    }
}
