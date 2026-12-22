package com.ethicalsource.compliance.directory;

import java.util.concurrent.atomic.AtomicReference;
import org.springframework.stereotype.Component;

/** Holds the Keycloak base URL and is read on every call, so tests can point it at a stub without a new context. */
@Component
class KeycloakAdminEndpoint {

    private final AtomicReference<String> url;

    KeycloakAdminEndpoint(KeycloakProperties props) {
        this.url = new AtomicReference<>(props.adminUrl());
    }

    String url() {
        return url.get();
    }

    void use(String newUrl) {
        url.set(newUrl);
    }
}
