package com.queriai.gateway.filter;

import org.springframework.cloud.gateway.filter.GlobalFilter;
import org.springframework.cloud.gateway.filter.GatewayFilterChain;
import org.springframework.core.Ordered;
import org.springframework.http.HttpHeaders;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ServerWebExchange;
import reactor.core.publisher.Mono;

/**
 * Global filter: injects security response headers on every outgoing response.
 *
 * These headers are independent of the route config so they cannot be
 * accidentally omitted from a new route definition.
 */
@Component
public class SecurityHeadersFilter implements GlobalFilter, Ordered {

    @Override
    public int getOrder() {
        return Ordered.LOWEST_PRECEDENCE - 1;
    }

    @Override
    public Mono<Void> filter(ServerWebExchange exchange, GatewayFilterChain chain) {
        return chain.filter(exchange).doFinally(signal -> {
            HttpHeaders headers = exchange.getResponse().getHeaders();
            headers.set("X-Content-Type-Options",  "nosniff");
            headers.set("X-Frame-Options",          "DENY");
            headers.set("X-XSS-Protection",         "1; mode=block");
            headers.set("Referrer-Policy",           "strict-origin-when-cross-origin");
            headers.set("Permissions-Policy",        "geolocation=(), camera=(), microphone=()");
            // CSP: adjust as needed for Angular app
            headers.set("Content-Security-Policy",
                "default-src 'self'; script-src 'self'; style-src 'self' 'unsafe-inline'");
        });
    }
}
