package com.ethicalsource.platform.security;

import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.security.oauth2.core.DelegatingOAuth2TokenValidator;
import org.springframework.security.oauth2.core.OAuth2Error;
import org.springframework.security.oauth2.core.OAuth2TokenValidator;
import org.springframework.security.oauth2.core.OAuth2TokenValidatorResult;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.jwt.JwtValidators;
import org.springframework.security.oauth2.jwt.NimbusJwtDecoder;
import org.springframework.web.client.RestTemplate;

public final class PlatformJwtDecoders {

    private PlatformJwtDecoders() {}

    public static JwtDecoder create(PlatformSecurityProperties props) {
        require(props.issuer(), "esp.security.issuer");
        require(props.jwkSetUri(), "esp.security.jwk-set-uri");
        var decoder = NimbusJwtDecoder.withJwkSetUri(props.jwkSetUri().toString())
                .restOperations(boundedRestTemplate(props)).build();
        // Issuer and keys come from different hosts, so the issuer is validated, not discovered.
        OAuth2TokenValidator<Jwt> audience = jwt -> jwt.getAudience() != null
                        && jwt.getAudience().contains(props.audience())
                ? OAuth2TokenValidatorResult.success()
                : OAuth2TokenValidatorResult.failure(
                        new OAuth2Error("invalid_token", "Required audience is missing", null));
        // A token without sub cannot name a principal; reject it here so it is a 401, not a 500 later.
        OAuth2TokenValidator<Jwt> subject = jwt -> jwt.getSubject() != null && !jwt.getSubject().isBlank()
                ? OAuth2TokenValidatorResult.success()
                : OAuth2TokenValidatorResult.failure(new OAuth2Error("invalid_token", "Subject is missing", null));
        decoder.setJwtValidator(new DelegatingOAuth2TokenValidator<>(
                JwtValidators.createDefaultWithIssuer(props.issuer().toString()), audience, subject));
        return decoder;
    }

    private static void require(Object value, String property) {
        if (value == null) {
            throw new IllegalStateException("Required property '" + property + "' is not set");
        }
    }

    // The default 15s timeouts would hold a request thread for that long on every call while Keycloak is down.
    private static RestTemplate boundedRestTemplate(PlatformSecurityProperties props) {
        var factory = new SimpleClientHttpRequestFactory();
        factory.setConnectTimeout(props.jwksConnectTimeout());
        factory.setReadTimeout(props.jwksReadTimeout());
        return new RestTemplate(factory);
    }
}
