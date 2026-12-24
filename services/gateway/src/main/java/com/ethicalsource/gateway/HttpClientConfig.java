package com.ethicalsource.gateway;

import java.io.FilterInputStream;
import java.io.IOException;
import java.io.InputStream;
import org.apache.hc.client5.http.classic.ExecChain;
import org.apache.hc.client5.http.impl.DefaultHttpRequestRetryStrategy;
import org.apache.hc.core5.http.ClassicHttpRequest;
import org.apache.hc.core5.http.ClassicHttpResponse;
import org.apache.hc.core5.http.HttpException;
import org.apache.hc.core5.http.HttpResponse;
import org.apache.hc.core5.http.io.entity.HttpEntityWrapper;
import org.apache.hc.core5.http.protocol.HttpContext;
import org.springframework.boot.http.client.HttpComponentsClientHttpRequestFactoryBuilder;
import org.springframework.boot.http.client.autoconfigure.ClientHttpRequestFactoryBuilderCustomizer;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.MediaType;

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

    @Bean
    ClientHttpRequestFactoryBuilderCustomizer<HttpComponentsClientHttpRequestFactoryBuilder> streamsEndWithTheirReader() {
        return builder -> builder.withHttpClientCustomizer(client -> client
                .addExecInterceptorFirst("end-streams-on-close", HttpClientConfig::endStreamOnClose));
    }

    /** Still retries a lost connection; the default also retries 429 and 503, silently waiting out Retry-After. */
    private static final class NoRetryOnAnswers extends DefaultHttpRequestRetryStrategy {
        @Override
        public boolean retryRequest(HttpResponse response, int execCount, HttpContext context) {
            return false;
        }
    }

    // Closing a response normally reads it to its end, which an event stream does not have.
    private static ClassicHttpResponse endStreamOnClose(ClassicHttpRequest request, ExecChain.Scope scope,
            ExecChain chain) throws IOException, HttpException {
        var response = chain.proceed(request, scope);
        var entity = response.getEntity();
        if (entity != null && entity.getContentType() != null
                && entity.getContentType().startsWith(MediaType.TEXT_EVENT_STREAM_VALUE)) {
            response.setEntity(new HttpEntityWrapper(entity) {
                @Override
                public InputStream getContent() throws IOException {
                    return new FilterInputStream(super.getContent()) {
                        @Override
                        public void close() {
                            scope.execRuntime.discardEndpoint();
                        }
                    };
                }
            });
        }
        return response;
    }
}
