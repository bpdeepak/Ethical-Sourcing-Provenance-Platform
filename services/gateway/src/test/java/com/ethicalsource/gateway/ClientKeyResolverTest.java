package com.ethicalsource.gateway;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;

class ClientKeyResolverTest {

    private final ClientKeyResolver resolver = new ClientKeyResolver(List.of("10.0.0.0/8"));

    private static MockHttpServletRequest request(String peer, String... forwardedLines) {
        var request = new MockHttpServletRequest();
        request.setRemoteAddr(peer);
        for (var line : forwardedLines) {
            request.addHeader("X-Forwarded-For", line);
        }
        return request;
    }

    @Test
    void forwardedForIsIgnoredWhenPeerIsNotTrusted() {
        assertThat(resolver.clientIp(request("192.0.2.7", "198.51.100.1"))).isEqualTo("192.0.2.7");
    }

    @Test
    void spoofedLeftmostEntryIsSkippedForTheRightmostUntrustedHop() {
        assertThat(resolver.clientIp(request("10.0.0.1", "6.6.6.6, 203.0.113.9, 10.0.0.2")))
                .isEqualTo("203.0.113.9");
    }

    @Test
    void multiHopChainWalksPastEveryTrustedProxy() {
        assertThat(resolver.clientIp(request("10.0.0.1", "203.0.113.9, 10.1.1.1, 10.2.2.2")))
                .isEqualTo("203.0.113.9");
    }

    @Test
    void headerRepeatedOnSeveralLinesIsJoinedInOrder() {
        // The first line is client-supplied; the proxy appended the real client on the second line.
        assertThat(resolver.clientIp(request("10.0.0.1", "6.6.6.6", "203.0.113.9, 10.1.1.1")))
                .isEqualTo("203.0.113.9");
    }

    @Test
    void attackerLineAfterTheProxyLineCannotHideTheRealClient() {
        assertThat(resolver.clientIp(request("10.0.0.1", "203.0.113.9", "10.1.1.1")))
                .isEqualTo("203.0.113.9");
    }

    @Test
    void allTrustedChainFallsBackToThePeer() {
        assertThat(resolver.clientIp(request("10.0.0.1", "10.1.1.1, 10.2.2.2"))).isEqualTo("10.0.0.1");
    }

    @Test
    void garbageEntryIsNeverTrusted() {
        assertThat(resolver.clientIp(request("10.0.0.1", "203.0.113.9, not-an-ip"))).isEqualTo("not-an-ip");
    }

    @Test
    void noForwardedHeaderUsesThePeer() {
        assertThat(resolver.clientIp(request("10.0.0.1"))).isEqualTo("10.0.0.1");
    }
}
