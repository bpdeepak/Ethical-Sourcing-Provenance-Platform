package com.ethicalsource.gateway;

import jakarta.servlet.http.HttpServletRequest;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.security.web.util.matcher.IpAddressMatcher;

/** Identifies the caller: the JWT subject when authenticated, otherwise the client IP. */
class ClientKeyResolver {

    private final List<IpAddressMatcher> trustedProxies;

    ClientKeyResolver(List<String> trustedProxies) {
        this.trustedProxies = trustedProxies.stream().map(String::trim).filter(s -> !s.isEmpty())
                .map(IpAddressMatcher::new).toList();
    }

    boolean isAuthenticated() {
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        return auth instanceof JwtAuthenticationToken token && token.isAuthenticated();
    }

    String resolve(HttpServletRequest request) {
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        if (auth instanceof JwtAuthenticationToken token && token.isAuthenticated()) {
            return "user:" + token.getToken().getSubject();
        }
        return "ip:" + clientIp(request);
    }

    // Walk X-Forwarded-For from the right: the first hop that is not our own proxy is the real client.
    String clientIp(HttpServletRequest request) {
        var peer = request.getRemoteAddr();
        var lines = Collections.list(request.getHeaders("X-Forwarded-For"));
        if (lines.isEmpty() || !isTrusted(peer)) {
            return peer;
        }
        // A repeated header is one logical list; reading only the first line would let a client hide behind it.
        var hops = lines.stream().flatMap(line -> Arrays.stream(line.split(","))).map(String::trim).filter(s -> !s.isEmpty()).toList();
        for (int i = hops.size() - 1; i >= 0; i--) {
            if (!isTrusted(hops.get(i))) {
                return hops.get(i);
            }
        }
        return peer;
    }

    private boolean isTrusted(String address) {
        for (var matcher : trustedProxies) {
            try {
                if (matcher.matches(address)) {
                    return true;
                }
            } catch (IllegalArgumentException e) {
                return false; // not an IP literal (garbage header): never trusted
            }
        }
        return false;
    }
}
