package com.ethicalsource.gateway;

import org.apache.hc.client5.http.impl.DefaultHttpRequestRetryStrategy;
import org.apache.hc.core5.http.HttpResponse;
import org.apache.hc.core5.http.protocol.HttpContext;
import org.springframework.boot.http.client.HttpComponentsClientHttpRequestFactoryBuilder;
import org.springframework.boot.http.client.autoconfigure.ClientHttpRequestFactoryBuilderCustomizer;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration
class HttpClientConfig {

    private static final int MAX_CONNECTIONS_PER_UPSTREAM = 200;
    private static final int MAX_CONNECTIONS = 500;

    // Every open event stream holds a connection, and the default of 5 per upstream would block the sixth.
    @Bean
    ClientHttpRequestFactoryBuilderCustomizer<HttpComponentsClientHttpRequestFactoryBuilder> connectionPoolSize() {
        return builder -> builder.withConnectionManagerCustomizer(pool -> pool
                .setMaxConnPerRoute(MAX_CONNECTIONS_PER_UPSTREAM)
                .setMaxConnTotal(MAX_CONNECTIONS));
    }

    @Bean
    ClientHttpRequestFactoryBuilderCustomizer<HttpComponentsClientHttpRequestFactoryBuilder> answersPassedOnAsTheyAre() {
        return builder -> builder.withHttpClientCustomizer(client -> client
                .setRetryStrategy(new NoRetryOnAnswers()));
    }

    /** Still retries a lost connection; the default also retries 429 and 503, silently waiting out Retry-After. */
    private static final class NoRetryOnAnswers extends DefaultHttpRequestRetryStrategy {
        @Override
        public boolean retryRequest(HttpResponse response, int execCount, HttpContext context) {
            return false;
        }
    }
}
