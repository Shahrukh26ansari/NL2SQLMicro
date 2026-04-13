package com.queriai.gateway.filter;

import lombok.extern.slf4j.Slf4j;
import org.springframework.cloud.gateway.filter.GlobalFilter;
import org.springframework.cloud.gateway.filter.GatewayFilterChain;
import org.springframework.core.Ordered;
import org.springframework.http.server.reactive.ServerHttpRequest;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ServerWebExchange;
import reactor.core.publisher.Mono;

/**
 * Global filter: structured request/response logging with timing.
 *
 * Logs: method, path, clientIp, status, durationMs — suitable for ELK ingestion.
 * Order: HIGHEST_PRECEDENCE + 1 so it wraps all other filters.
 *
 * NOTE: Does NOT log request bodies to avoid leaking sensitive data (queries/tokens).
 */
@Slf4j
@Component
public class RequestLoggingFilter implements GlobalFilter, Ordered {

    @Override
    public int getOrder() {
        return Ordered.HIGHEST_PRECEDENCE + 1;
    }

    @Override
    public Mono<Void> filter(ServerWebExchange exchange, GatewayFilterChain chain) {
        ServerHttpRequest req = exchange.getRequest();
        long start = System.currentTimeMillis();

        String clientIp = getClientIp(req);
        String method   = req.getMethod().name();
        String path     = req.getURI().getPath();
        String reqId    = req.getId();

        log.info("→ REQ  | id={} | {}: {} | ip={}", reqId, method, path, clientIp);

        return chain.filter(exchange).doFinally(signal -> {
            int status = exchange.getResponse().getStatusCode() != null
                ? exchange.getResponse().getStatusCode().value()
                : 0;
            long duration = System.currentTimeMillis() - start;

            if (status >= 400) {
                log.warn("← RESP | id={} | status={} | {}ms | {}: {}", reqId, status, duration, method, path);
            } else {
                log.info("← RESP | id={} | status={} | {}ms | {}: {}", reqId, status, duration, method, path);
            }
        });
    }

    private String getClientIp(ServerHttpRequest req) {
        String forwarded = req.getHeaders().getFirst("X-Forwarded-For");
        if (forwarded != null && !forwarded.isBlank()) {
            return forwarded.split(",")[0].trim();
        }
        return req.getRemoteAddress() != null
            ? req.getRemoteAddress().getAddress().getHostAddress()
            : "unknown";
    }
}
